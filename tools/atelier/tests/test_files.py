import os

import pytest

from atelier import files


@pytest.fixture
def root(tmp_path):
    (tmp_path / "root" / "sub").mkdir(parents=True)
    (tmp_path / "root" / "sub" / "a").write_bytes(b"inside")
    (tmp_path / "secret").write_bytes(b"secret")
    return tmp_path / "root"


def read(root, relative, limit=100):
    descriptor = files.open_directory(root)
    try:
        return files.read_regular(descriptor, relative, limit)
    finally:
        os.close(descriptor)


def test_reads(root):
    assert read(root, "sub/a") == b"inside"


@pytest.mark.parametrize("path", ["../secret", "/etc/hostname", "sub/../sub/a", "./sub/a", "sub//a", "a\\b", "a\0", "", 3])
def test_unsafe_paths(root, path):
    with pytest.raises(files.UnsafeFile, match="unsafe path"):
        read(root, path)


def test_links_are_not_followed(root):
    os.symlink(root.parent / "secret", root / "file-link")
    os.symlink(root / "sub", root / "dir-link")
    for path in ("file-link", "dir-link/a"):
        with pytest.raises(files.UnsafeFile, match="symlink"):
            read(root, path)


def test_swap_for_a_link_just_before_the_open(root, monkeypatch):
    real_open = os.open

    def swapping_open(path, flags, *args, **kwargs):
        if path == "a":
            (root / "sub" / "a").unlink()
            os.symlink(root.parent / "secret", root / "sub" / "a")
        return real_open(path, flags, *args, **kwargs)

    descriptor = files.open_directory(root)
    monkeypatch.setattr(os, "open", swapping_open)
    with pytest.raises(files.UnsafeFile, match="symlink"):
        files.read_regular(descriptor, "sub/a", 100)
    os.close(descriptor)


def test_fifo_does_not_block(root):
    os.mkfifo(root / "pipe")
    with pytest.raises(files.UnsafeFile, match="regular"):
        read(root, "pipe")


def test_missing_and_directory(root):
    for path in ("absent", "sub"):
        with pytest.raises(files.UnsafeFile):
            read(root, path)


def test_bounded(root):
    assert read(root, "sub/a", limit=6) == b"inside"
    with pytest.raises(files.UnsafeFile, match="too large"):
        read(root, "sub/a", limit=5)


def test_replace_does_not_write_through_a_link(root):
    os.symlink(root.parent / "secret", root / "out")
    descriptor = files.open_directory(root)
    files.replace_file(descriptor, "out", b"new")
    os.close(descriptor)
    assert (root.parent / "secret").read_bytes() == b"secret"
    assert not (root / "out").is_symlink() and (root / "out").read_bytes() == b"new"
    assert sorted(p.name for p in root.iterdir()) == ["out", "sub"]
