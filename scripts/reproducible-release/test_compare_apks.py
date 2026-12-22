import contextlib
import io
import os
import tempfile
import unittest
import zipfile

import compare_apks


def apk(entries, when=(1981, 1, 1, 1, 1, 2), level=6, comment=b""):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as z:
        for name, data in entries:
            z.writestr(zipfile.ZipInfo(name, when), data, zipfile.ZIP_DEFLATED, level)
        z.comment = comment
    return out.getvalue()


ENTRIES = [("classes.dex", b"code" * 500), ("assets/dexopt/baseline.prof", b"profile")]


class CompareApksTest(unittest.TestCase):
    def run_main(self, first, second):
        with tempfile.TemporaryDirectory() as directory:
            paths = []
            for name, data in (("first.apk", first), ("second.apk", second)):
                paths.append(os.path.join(directory, name))
                if data is not None:
                    with open(paths[-1], "wb") as f:
                        f.write(data)
            out = io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
                status = compare_apks.main(paths)
        return status, out.getvalue()

    def test_identical_files_pass_and_report_both_hashes(self):
        status, out = self.run_main(apk(ENTRIES), apk(ENTRIES))
        self.assertEqual(0, status)
        self.assertEqual(2, out.count("sha256 "))
        self.assertIn("IDENTICAL", out)

    def test_changed_content_names_the_entry(self):
        status, out = self.run_main(apk(ENTRIES), apk([("classes.dex", b"edoc" * 500), ENTRIES[1]]))
        self.assertEqual(1, status)
        self.assertIn("differs: classes.dex: CRC", out)
        self.assertNotIn("differs: assets", out)

    def test_timestamp_alone_is_a_difference(self):
        status, out = self.run_main(apk(ENTRIES), apk(ENTRIES, when=(2026, 1, 1, 0, 0, 0)))
        self.assertEqual(1, status)
        self.assertIn("date_time", out)

    def test_same_content_compressed_differently_is_a_difference(self):
        status, out = self.run_main(apk(ENTRIES, level=9), apk(ENTRIES, level=0))
        self.assertEqual(1, status)
        self.assertIn("differs: classes.dex", out)

    def test_order_and_missing_entries_are_reported(self):
        status, out = self.run_main(apk(ENTRIES), apk(ENTRIES[::-1]))
        self.assertEqual(1, status)
        self.assertIn("different order", out)
        status, out = self.run_main(apk(ENTRIES), apk(ENTRIES[:1]))
        self.assertEqual(1, status)
        self.assertIn("only in the first: assets/dexopt/baseline.prof", out)

    def test_difference_outside_the_entries_still_fails(self):
        status, out = self.run_main(apk(ENTRIES), apk(ENTRIES, comment=b"x"))
        self.assertEqual(1, status)
        self.assertIn("outside the entries", out)

    def test_missing_or_broken_file_is_not_a_pass(self):
        self.assertEqual(2, self.run_main(apk(ENTRIES), None)[0])
        self.assertEqual(2, self.run_main(b"not a zip", b"not a zip either")[0])


if __name__ == "__main__":
    unittest.main()
