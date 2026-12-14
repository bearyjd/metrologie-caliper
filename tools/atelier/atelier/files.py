"""File access that never follows a symbolic link below a directory it holds open."""

import errno
import os
import secrets
import stat

_NO_FOLLOW = os.O_NOFOLLOW | os.O_CLOEXEC


class UnsafeFile(Exception):
    pass


def open_directory(path) -> int:
    return os.open(path, os.O_RDONLY | os.O_DIRECTORY | os.O_CLOEXEC)


def _open(name: str, flags: int, parent: int, relative: str) -> int:
    try:
        return os.open(name, flags | _NO_FOLLOW, dir_fd=parent)
    except OSError as error:
        # ELOOP for a final link; ENOTDIR for a link where a directory is wanted.
        link = error.errno == errno.ELOOP or (error.errno == errno.ENOTDIR and _is_link(name, parent))
        raise UnsafeFile(f"{relative}: {'symlink is not allowed' if link else error.strerror}") from error


def _is_link(name: str, parent: int) -> bool:
    return stat.S_ISLNK(os.stat(name, dir_fd=parent, follow_symlinks=False).st_mode)


def read_regular(directory: int, relative: object, limit: int) -> bytes:
    """The content of the regular file at `relative` below `directory`, at most `limit` bytes."""
    if not isinstance(relative, str) or "\\" in relative or "\0" in relative:
        raise UnsafeFile(f"unsafe path {relative!r}")
    *parents, name = relative.split("/")
    if any(part in ("", ".", "..") for part in [*parents, name]):
        raise UnsafeFile(f"unsafe path {relative!r}")
    opened = []
    try:
        for part in parents:
            opened.append(_open(part, os.O_RDONLY | os.O_DIRECTORY, opened[-1] if opened else directory, relative))
        # Non-blocking, so that a FIFO is opened and then refused instead of waiting for a writer.
        opened.append(_open(name, os.O_RDONLY | os.O_NONBLOCK, opened[-1] if opened else directory, relative))
        status = os.fstat(opened[-1])
        if not stat.S_ISREG(status.st_mode):
            raise UnsafeFile(f"{relative}: not a regular file")
        with os.fdopen(opened[-1], "rb", closefd=False) as stream:
            data = stream.read(limit + 1) if status.st_size <= limit else None
        if data is None or len(data) > limit:
            raise UnsafeFile(f"{relative}: too large (limit {limit} bytes)")
        return data
    finally:
        for descriptor in opened:
            os.close(descriptor)


def replace_file(directory: int, name: str, data: bytes) -> None:
    """Atomically make `name` in `directory` a new regular file; a link of that name is replaced, not followed."""
    staged = f".{secrets.token_hex(8)}.part"
    descriptor = os.open(staged, os.O_WRONLY | os.O_CREAT | os.O_EXCL | _NO_FOLLOW, 0o666, dir_fd=directory)
    try:
        with os.fdopen(descriptor, "wb") as stream:
            stream.write(data)
        os.replace(staged, name, src_dir_fd=directory, dst_dir_fd=directory)
    finally:
        remove(directory, staged)


def remove(directory: int, name: str) -> None:
    """Remove the entry `name` (the link itself if it is one); no error when there is none."""
    try:
        os.unlink(name, dir_fd=directory)
    except FileNotFoundError:
        pass
