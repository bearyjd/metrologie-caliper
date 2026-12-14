"""Upload a G-code file the user sliced to a printer's Moonraker server. Nothing here starts or queues a print.

One request is made, `POST /server/files/upload` with `print=false` (ADR-0017). The connection is plain HTTP,
follows no redirect and uses no proxy. The API key, if any, comes from the environment and is never written.
With a key set, no text from the server is printed: it could echo the key in a form that cannot be recognised.
"""

import hashlib
import http.client
import ipaddress
import json
import os
import re
import secrets
from pathlib import Path

from atelier.files import open_directory, read_regular

KEY_VARIABLE = "MOONRAKER_API_KEY"
DEFAULT_PORT = 7125
"""Moonraker's default port."""
DEFAULT_TIMEOUT_S = 120
LIMIT_BYTES = 512 * 1024**2
"""The whole file is held in memory."""
_ANSWER_LIMIT_BYTES = 64 * 1024
_CHUNK_BYTES = 64 * 1024
_UPLOAD_PATH = "/server/files/upload"
_FILE_NAME = re.compile(r"([A-Za-z0-9][A-Za-z0-9 ._+()-]{0,99})\.(?i:gcode)")
_HOST_NAME = re.compile(r"[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9.])?")
_COMMAND = re.compile(rb"^[ \t]*[GM][0-9]", re.MULTILINE)
_CHECK = "check the printer to see what it holds and whether it is doing anything"


class Refused(Exception):
    """Rejected here; nothing was sent."""


class Failed(Exception):
    """The server did not confirm an upload without a print."""


def send(host: str, port: int, path: Path, timeout: float) -> str:
    """Upload `path` and return the name it is stored under in the printer's `gcodes` folder."""
    _check_address(host, port, timeout)
    key = _api_key()
    name, data = _read_gcode(path)
    digest = hashlib.sha256(data).hexdigest()
    # The content is part of the name, so two different local files do not share one. A file changed on the
    # printer under that name is overwritten.
    stored = f"{name}-{digest[:12]}.gcode"
    try:
        status, answer = _post(host, port, timeout, key, stored, digest, data)
    except (OSError, http.client.HTTPException, UnicodeError) as error:
        detail = type(error).__name__ if key else _clean(str(error))
        raise Failed(f"the connection failed: {detail}; {_CHECK}") from error
    if status != 201:
        hint = f"; if the printer needs a key, set {KEY_VARIABLE}" if status == 401 else ""
        message = "" if key else f": {_clean(_server_message(answer))}"
        raise Failed(f"the server answered {status}{message}{hint}; {_CHECK}")
    if not _confirms(answer, stored):
        raise Failed(f"the server did not confirm an upload without a print; {_CHECK}")
    return stored


def _check_address(host: str, port: int, timeout: float) -> None:
    try:
        ipaddress.ip_address(host)
        plain = "%" not in host
    except ValueError:
        # A name ending in a number is read by the resolver as an address in a looser notation
        # (010.0.0.5 is 8.0.0.5), so the key and the file would go somewhere else.
        last = host.rstrip(".").rsplit(".", 1)[-1].lower()
        plain = _HOST_NAME.fullmatch(host) is not None and not (last.isdigit() or last.startswith("0x"))
    if not plain:
        raise Refused(f"--host takes a host name or an IP address only, not {host!r}")
    if not 0 < port < 65536:
        raise Refused(f"--port {port} is out of range")
    if not 0 < timeout <= 3600:
        raise Refused("--timeout must be above 0 and at most 3600 seconds")


def _api_key() -> str | None:
    key = os.environ.get(KEY_VARIABLE, "")
    if key and not re.fullmatch(r"[!-~]+", key):
        # Not echoed: it is a secret even when it is wrong.
        raise Refused(f"{KEY_VARIABLE} holds spaces, line breaks or non-ASCII characters")
    return key or None


def _read_gcode(path: Path) -> tuple[str, bytes]:
    match = _FILE_NAME.fullmatch(path.name)
    if not match:
        raise Refused(
            f"{path.name!r}: need a .gcode file from your slicer, named with ASCII letters, digits, spaces or ._+()-"
        )
    directory = open_directory(path.parent)
    try:
        data = read_regular(directory, path.name, LIMIT_BYTES)
    finally:
        os.close(directory)
    if b"\0" in data or data.startswith(b"PK") or not _COMMAND.search(data):
        raise Refused(f"{path.name}: not a text G-code file (binary, an archive, or without any G or M command)")
    return match[1], data


def _post(host, port, timeout, key, stored, digest, data) -> tuple[int, bytes]:
    boundary = f"metrologie-{secrets.token_hex(16)}"
    fields = {"root": "gcodes", "print": "false", "checksum": digest}
    head = "".join(
        f'--{boundary}\r\nContent-Disposition: form-data; name="{field}"\r\n\r\n{value}\r\n'
        for field, value in fields.items()
    )
    head += (
        f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{stored}"\r\n'
        "Content-Type: application/octet-stream\r\n\r\n"
    )
    head = head.encode("ascii")
    tail = f"\r\n--{boundary}--\r\n".encode("ascii")

    def body():
        # In pieces, so that the timeout bounds each send and not the whole transfer.
        yield head
        view = memoryview(data)
        for start in range(0, len(view), _CHUNK_BYTES):
            yield view[start : start + _CHUNK_BYTES]
        yield tail

    headers = {
        "Content-Type": f"multipart/form-data; boundary={boundary}",
        "Content-Length": str(len(head) + len(data) + len(tail)),
    }
    if key:
        headers["X-Api-Key"] = key
    # HTTPConnection, unlike urllib, neither follows redirects nor reads proxy variables.
    connection = http.client.HTTPConnection(host, port, timeout=timeout)
    try:
        connection.connect()
        unsent = None
        try:
            connection.request("POST", _UPLOAD_PATH, body=body(), headers=headers)
        except (ConnectionError, TimeoutError) as error:
            # A server may refuse from the headers alone and close or stop reading; its answer can still be there.
            unsent = error
        try:
            response = connection.getresponse()
            status, answer = response.status, response.read(_ANSWER_LIMIT_BYTES + 1)
            if status == 201 and (response.length or len(answer) > _ANSWER_LIMIT_BYTES):
                # A bounded read returns a cut or over-long body without complaint; neither confirms anything.
                raise http.client.IncompleteRead(answer)
        except (OSError, http.client.HTTPException) as error:
            raise unsent or error
        if unsent and status == 201:
            # Success cannot be believed for a body that was not taken.
            raise unsent
        return status, answer
    finally:
        connection.close()


def _confirms(answer: bytes, stored: str) -> bool:
    try:
        reply = json.loads(answer)
        item = reply["item"]
        return (
            item["root"] == "gcodes"
            and item["path"] == stored
            and reply["print_started"] is False
            and reply["print_queued"] is False
        )
    except (ValueError, KeyError, TypeError, RecursionError):
        return False


def _server_message(answer: bytes) -> str:
    try:
        return str(json.loads(answer)["error"]["message"])
    except (ValueError, KeyError, TypeError, RecursionError):
        return answer.decode("utf-8", "replace")


def _clean(text: str) -> str:
    """Text made safe to print: no control characters, short."""
    return "".join(c if c.isprintable() else " " for c in text)[:200]
