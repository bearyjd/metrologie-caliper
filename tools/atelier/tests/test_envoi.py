"""`envoi` against a fake Moonraker on the loopback address. No test contacts a printer.

The fake server accepts one request shape: method, path, header names and form field names are allow-listed
exactly. Anything else is recorded as a violation and fails the test.
"""

import hashlib
import http.client
import json
import socket
import threading
from email import policy
from email.parser import BytesParser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from atelier import envoi
from atelier.__main__ import main

KEY_VARIABLE = "MOONRAKER_API_KEY"
KEY = "0123456789abcdef0123456789abcdef"
GCODE = b"; sliced by the user\nG28\nG1 X10 Y10 F3000\nM104 S0\n"
UPLOAD = "POST /server/files/upload HTTP/1.1"
HEADERS = {"host", "accept-encoding", "content-type", "content-length"}


class FakeMoonraker:
    def __init__(self):
        self.requests = []
        self.violations = []
        self.status = 201
        self.reply = None
        """Bytes to answer with instead of the normal success body."""
        self.reply_headers = {}
        self.with_key = False
        self.read_body = True
        """False: answer from the headers alone and close, leaving the body unread."""
        self.missing = 0
        """Bytes announced in Content-Length beyond those sent before closing."""
        self.raw = None
        """A whole response written as it is, before closing."""
        self.hold = None
        """An event to wait for after answering, with the connection open and the body unread."""
        fake = self

        class Handler(BaseHTTPRequestHandler):
            def __getattr__(self, name):
                if name.startswith("do_"):
                    return lambda: fake.handle(self)
                raise AttributeError(name)

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, kwargs={"poll_interval": 0.02}, daemon=True)
        self.thread.start()

    def handle(self, request):
        length = int(request.headers.get("Content-Length", 0))
        body = request.rfile.read(length) if self.read_body else b""
        record = {"headers": {k.lower(): v for k, v in request.headers.items()}}
        self.requests.append(record)
        # The request line as sent: `request.path` has leading slashes collapsed.
        if request.requestline != UPLOAD:
            self.violations.append(f"unexpected request {request.requestline}")
        else:
            self.check_headers(request)
            if self.read_body:
                self.check(request, body, record)
        if not self.read_body or self.missing or self.raw:
            request.close_connection = True
        if self.raw:
            request.wfile.write(self.raw)
            return
        reply = self.reply
        if reply is None:
            reply = json.dumps({
                "item": {"path": record.get("filename", ""), "root": "gcodes"},
                "print_started": False, "print_queued": False, "action": "create_file",
            }).encode()
        request.send_response(self.status)
        for name, value in self.reply_headers.items():
            request.send_header(name, value)
        request.send_header("Content-Length", str(len(reply) + self.missing))
        request.end_headers()
        request.wfile.write(reply)
        if self.hold:
            self.hold.wait(30)

    def check_headers(self, request):
        names = [name.lower() for name in request.headers.keys()]
        allowed = HEADERS | ({"x-api-key"} if self.with_key else set())
        if sorted(names) != sorted(allowed):
            self.violations.append(f"headers {sorted(names)}")
        content_type = request.headers.get("Content-Type", "")
        if not content_type.startswith("multipart/form-data; boundary="):
            self.violations.append(f"content type {content_type}")

    def check(self, request, body, record):
        content_type = request.headers.get("Content-Type", "")
        message = BytesParser(policy=policy.HTTP).parsebytes(f"Content-Type: {content_type}\r\n\r\n".encode() + body)
        fields = {}
        for part in message.iter_parts():
            name = part.get_param("name", header="content-disposition")
            if name in fields:
                self.violations.append(f"field {name} twice")
            fields[name] = part.get_payload(decode=True)
            if name == "file":
                record["filename"] = part.get_filename()
        record["fields"] = fields
        if set(fields) != {"root", "print", "checksum", "file"}:
            self.violations.append(f"fields {sorted(fields)}")
        elif fields["root"] != b"gcodes" or fields["print"] != b"false":
            self.violations.append(f"root={fields['root']!r} print={fields['print']!r}")
        elif fields["checksum"].decode() != hashlib.sha256(fields["file"]).hexdigest():
            self.violations.append("checksum does not match the file")

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()


@pytest.fixture(autouse=True)
def environment(monkeypatch):
    monkeypatch.delenv(KEY_VARIABLE, raising=False)


@pytest.fixture(autouse=True)
def loopback_only(monkeypatch):
    """A test that would reach beyond this machine fails before the connection is made."""
    connect = socket.socket.connect

    def guarded(self, address):
        assert address[0] in ("127.0.0.1", "::1"), f"a test tried to connect to {address}"
        return connect(self, address)

    monkeypatch.setattr(socket.socket, "connect", guarded)


@pytest.fixture
def printer():
    fake = FakeMoonraker()
    yield fake
    fake.close()
    assert fake.violations == []


@pytest.fixture
def gcode(tmp_path):
    def write(name="case.gcode", content=GCODE):
        path = tmp_path / name
        path.write_bytes(content)
        return path

    return write


def send(printer, path, *extra, host="127.0.0.1"):
    return main(["envoi", "--host", host, "--port", str(printer.port), *extra, str(path)])


def stored_name(content=GCODE, stem="case"):
    return f"{stem}-{hashlib.sha256(content).hexdigest()[:12]}.gcode"


def test_uploads_once_without_starting(printer, gcode, capsys):
    assert send(printer, gcode()) == 0
    (request,) = printer.requests
    assert request["filename"] == stored_name()
    assert request["fields"]["file"] == GCODE
    assert request["fields"]["print"] == b"false"
    output = capsys.readouterr().out
    assert f"gcodes/{stored_name()}" in output
    assert "nothing was started" in output


def test_a_large_file_arrives_whole(printer, gcode):
    content = GCODE + b"G1 X1 Y1\n" * 500_000
    assert send(printer, gcode(content=content)) == 0
    assert printer.requests[0]["fields"]["file"] == content


def test_different_content_never_takes_the_same_name(printer, gcode):
    other = GCODE + b"G1 Z5\n"
    assert send(printer, gcode()) == 0
    assert send(printer, gcode(content=other)) == 0
    assert [r["filename"] for r in printer.requests] == [stored_name(), stored_name(other)]


def test_names_from_a_slicer_are_accepted(printer, gcode):
    assert send(printer, gcode("Phone case (v2)_PLA+_1h2m.GCODE")) == 0
    assert printer.requests[0]["filename"] == stored_name(stem="Phone case (v2)_PLA+_1h2m")


def test_the_api_key_is_sent_and_never_shown_or_stored(printer, gcode, tmp_path, monkeypatch, capsys):
    monkeypatch.setenv(KEY_VARIABLE, KEY)
    monkeypatch.chdir(tmp_path)
    monkeypatch.setenv("HOME", str(tmp_path))
    printer.with_key = True
    path = gcode()
    assert send(printer, path) == 0
    assert printer.requests[0]["headers"]["x-api-key"] == KEY
    captured = capsys.readouterr()
    assert KEY not in captured.out + captured.err
    assert list(tmp_path.rglob("*")) == [path]


def test_an_empty_api_key_sends_no_header(printer, gcode, monkeypatch):
    monkeypatch.setenv(KEY_VARIABLE, "")
    assert send(printer, gcode()) == 0
    assert "x-api-key" not in printer.requests[0]["headers"]


@pytest.mark.parametrize("key", [KEY + "\n", "two words", "cle-é", KEY + "\r\nX-Other: 1"])
def test_a_malformed_api_key_is_refused_without_echoing_it(printer, gcode, monkeypatch, capsys, key):
    monkeypatch.setenv(KEY_VARIABLE, key)
    assert send(printer, gcode()) == 2
    captured = capsys.readouterr()
    assert KEY_VARIABLE in captured.err
    assert key.strip() not in captured.out + captured.err
    assert printer.requests == []


@pytest.mark.parametrize("option", ["--api-key", "--print", "--start", "--path", "--root"])
def test_there_is_no_option_for_a_key_or_for_printing(printer, gcode, option):
    with pytest.raises(SystemExit) as exit_:
        send(printer, gcode(), option, "x")
    assert exit_.value.code == 2
    assert printer.requests == []


ITEM = {"path": stored_name(), "root": "gcodes"}
NOT_STARTED = {"print_started": False, "print_queued": False}


@pytest.mark.parametrize(
    "reply",
    [
        {"item": ITEM, "print_started": True, "print_queued": False},
        {"item": ITEM, "print_started": False, "print_queued": True},
        {"item": ITEM},
        {"item": ITEM, "print_started": 0, "print_queued": 0},
        NOT_STARTED,
        NOT_STARTED | {"item": {"path": "other.gcode", "root": "gcodes"}},
        NOT_STARTED | {"item": {"path": stored_name(), "root": "config"}},
        [],
        b"<html>welcome</html>",
    ],
)
def test_an_answer_that_does_not_confirm_is_a_failure(printer, gcode, capsys, reply):
    printer.reply = reply if isinstance(reply, bytes) else json.dumps(reply).encode()
    assert send(printer, gcode()) == 1
    captured = capsys.readouterr()
    assert "check the printer" in captured.err
    assert "nothing was started" not in captured.out


@pytest.mark.parametrize("status", [200, 401, 403, 422, 500])
def test_an_error_status_is_a_failure_and_server_text_is_cleaned(printer, gcode, monkeypatch, capsys, status):
    monkeypatch.setenv(KEY_VARIABLE, KEY)
    printer.with_key = True
    printer.status = status
    # A server that echoes the key, colours the terminal and pads so that truncation would cut the key.
    printer.reply = json.dumps({"error": {"code": status, "message": "\x1b[31m" + "x" * 180 + KEY}}).encode()
    assert send(printer, gcode()) == 1
    error = capsys.readouterr().err
    assert str(status) in error
    assert "\x1b" not in error
    assert KEY[:8] not in error


def test_without_a_key_the_server_message_is_shown_cleaned(printer, gcode, capsys):
    printer.status = 500
    printer.reply = json.dumps({"error": {"code": 500, "message": "\x1b[31mdisk " + "x" * 500}}).encode()
    assert send(printer, gcode()) == 1
    error = capsys.readouterr().err
    assert "answered 500:  [31mdisk xxx" in error
    assert "\x1b" not in error
    assert "x" * 201 not in error


@pytest.mark.parametrize(
    "reply",
    [
        b"<p>Invalid key demo&amp;key</p>",
        b'{"detail": "demo\\u0026key"}',
        b'{"error": {"message": "demo%26key"}}',
    ],
)
def test_with_a_key_no_server_text_is_shown_in_any_encoding(printer, gcode, monkeypatch, capsys, reply):
    monkeypatch.setenv(KEY_VARIABLE, "demo&key")
    printer.with_key = True
    printer.status = 403
    printer.reply = reply
    assert send(printer, gcode()) == 1
    error = capsys.readouterr().err
    assert "answered 403" in error
    assert "demo" not in error


def test_with_a_key_a_garbled_status_line_is_not_echoed(printer, gcode, monkeypatch, capsys):
    monkeypatch.setenv(KEY_VARIABLE, KEY)
    printer.with_key = True

    def garbled(response):
        raise http.client.BadStatusLine(f"you sent {KEY[:16]}")

    monkeypatch.setattr(http.client.HTTPConnection, "getresponse", garbled)
    assert send(printer, gcode()) == 1
    error = capsys.readouterr().err
    assert "the connection failed: BadStatusLine" in error
    assert KEY[:8] not in error


def test_a_confirmation_cut_short_of_its_announced_length_is_a_failure(printer, gcode, capsys):
    printer.missing = 400
    assert send(printer, gcode()) == 1
    captured = capsys.readouterr()
    assert "check the printer" in captured.err
    assert "nothing was started" not in captured.out


def test_an_unauthorised_answer_names_the_variable(printer, gcode, capsys):
    printer.status = 401
    printer.reply = b"Unauthorized"
    assert send(printer, gcode()) == 1
    assert KEY_VARIABLE in capsys.readouterr().err


LARGE = GCODE + b"G1 X1 Y1\n" * 1_000_000
"""Far more than the socket buffers hold, so a server that stops reading breaks the send."""


@pytest.mark.parametrize("status", [401, 413])
def test_a_refusal_sent_before_the_body_is_read_is_reported(printer, gcode, capsys, status):
    printer.read_body = False
    printer.status = status
    printer.reply = json.dumps({"error": {"code": status, "message": "refused early"}}).encode()
    assert send(printer, gcode(content=LARGE)) == 1
    error = capsys.readouterr().err
    assert f"answered {status}: refused early" in error
    assert (KEY_VARIABLE in error) == (status == 401)


def test_a_confirmation_of_a_body_that_was_not_taken_is_a_failure(printer, gcode, capsys):
    printer.read_body = False
    printer.reply = json.dumps(NOT_STARTED | {"item": {"path": stored_name(LARGE), "root": "gcodes"}}).encode()
    assert send(printer, gcode(content=LARGE)) == 1
    captured = capsys.readouterr()
    assert "the connection failed" in captured.err
    assert "nothing was started" not in captured.out


def test_a_refusal_on_a_connection_left_open_is_reported(printer, gcode, capsys):
    printer.read_body = False
    printer.hold = threading.Event()
    printer.status = 401
    printer.reply = b"Unauthorized"
    try:
        assert send(printer, gcode(content=LARGE), "--timeout", "1") == 1
    finally:
        printer.hold.set()
    error = capsys.readouterr().err
    assert "answered 401" in error
    assert KEY_VARIABLE in error


def test_a_chunked_confirmation_cut_inside_a_chunk_is_a_failure(printer, gcode, capsys):
    confirmation = json.dumps(NOT_STARTED | {"item": ITEM}).encode()
    # One chunk announced a byte longer than what is sent: exactly as much as a bounded read takes.
    size = 64 * 1024
    printer.raw = (
        b"HTTP/1.1 201 Created\r\nTransfer-Encoding: chunked\r\n\r\n"
        + f"{size + 1:x}\r\n".encode()
        + confirmation.ljust(size)
    )
    assert send(printer, gcode()) == 1
    captured = capsys.readouterr()
    assert "check the printer" in captured.err
    assert "nothing was started" not in captured.out


def test_the_fake_server_rejects_a_path_with_extra_slashes():
    fake = FakeMoonraker()
    try:
        with socket.create_connection(("127.0.0.1", fake.port), timeout=10) as client:
            client.sendall(b"POST //server/files/upload HTTP/1.1\r\nHost: x\r\nContent-Length: 0\r\n\r\n")
            client.recv(1024)
    finally:
        fake.close()
    assert fake.violations == ["unexpected request POST //server/files/upload HTTP/1.1"]


def test_a_redirect_is_not_followed(printer, gcode, monkeypatch):
    monkeypatch.setenv(KEY_VARIABLE, KEY)
    printer.with_key = True
    printer.status = 307
    printer.reply_headers = {"Location": f"http://127.0.0.1:{printer.port}/printer/print/start"}
    assert send(printer, gcode()) == 1
    assert len(printer.requests) == 1


def test_proxy_variables_are_ignored(printer, gcode, monkeypatch):
    for name in ("http_proxy", "HTTP_PROXY", "ALL_PROXY", "all_proxy"):
        monkeypatch.setenv(name, "http://192.0.2.1:9")
    monkeypatch.delenv("no_proxy", raising=False)
    monkeypatch.delenv("NO_PROXY", raising=False)
    assert send(printer, gcode()) == 0
    assert len(printer.requests) == 1


def test_an_unreachable_printer_is_a_failure(gcode, capsys):
    with socket.socket() as unused:
        unused.bind(("127.0.0.1", 0))
        port = unused.getsockname()[1]
        assert main(["envoi", "--host", "127.0.0.1", "--port", str(port), str(gcode())]) == 1
    assert "check the printer" in capsys.readouterr().err


@pytest.mark.parametrize(
    "name",
    ["case.stl", "case.3mf", "case.gcode.3mf", "case", ".hidden.gcode", 'a"b.gcode', "a\nb.gcode",
     "a;b.gcode", "é.gcode", "a" * 101 + ".gcode"],
)
def test_a_wrong_file_name_is_refused(printer, gcode, name):
    assert send(printer, gcode(name)) == 2
    assert printer.requests == []


@pytest.mark.parametrize(
    "content",
    [b"", b"PK\x03\x04G1 X1\n", b"G1 X1\n\x00", b"solid case\nendsolid case\n", b"; G1 X1\n"],
)
def test_content_that_is_not_gcode_is_refused(printer, gcode, content):
    assert send(printer, gcode(content=content)) == 2
    assert printer.requests == []


def test_a_link_a_directory_and_a_missing_file_are_refused(printer, gcode, tmp_path):
    link = tmp_path / "link.gcode"
    link.symlink_to(gcode())
    (tmp_path / "folder.gcode").mkdir()
    for path in (link, tmp_path / "folder.gcode", tmp_path / "absent.gcode", tmp_path / "no" / "case.gcode"):
        assert send(printer, path) == 2, path
    assert printer.requests == []


def test_an_oversized_file_is_refused(printer, gcode, monkeypatch):
    monkeypatch.setattr(envoi, "LIMIT_BYTES", len(GCODE) - 1)
    assert send(printer, gcode()) == 2
    assert printer.requests == []


@pytest.mark.parametrize(
    "host",
    ["http://127.0.0.1", "127.0.0.1/printer/print/start", "127.0.0.1:7125", "user@127.0.0.1",
     "127.0.0.1\r\nX-Other: 1", "fe80::1%\r\n", "-h", "",
     # The resolver reads these as other addresses than they look like (010.0.0.5 is 8.0.0.5).
     "010.0.0.5", "10.5", "0x0a.0.0.5", "10.0.0.0X5", "010.0.0.5.", "167772165"],
)
def test_a_host_that_is_more_than_a_host_is_refused(printer, gcode, host):
    assert main(["envoi", f"--host={host}", "--port", str(printer.port), str(gcode())]) == 2
    assert printer.requests == []


@pytest.mark.parametrize("option", [("--port", "0"), ("--port", "65536"), ("--timeout", "0")])
def test_a_port_or_timeout_out_of_range_is_refused(printer, gcode, option):
    assert main(["envoi", "--host", "127.0.0.1", "--port", str(printer.port), *option, str(gcode())]) == 2
    assert printer.requests == []
