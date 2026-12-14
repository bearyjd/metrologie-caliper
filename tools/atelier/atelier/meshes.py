"""Read the triangle meshes of STL and 3MF files and answer questions about them."""

import io
import struct
import tempfile
import zipfile
from dataclasses import dataclass
from pathlib import Path
from xml.etree import ElementTree

import numpy as np
from lib3mf import get_wrapper

_CORE = "{http://schemas.microsoft.com/3dmanufacturing/core/2015/02}"
_MODEL_PATH = "3D/3dmodel.model"
_MAX_UNPACKED_BYTES = 192 * 1024 * 1024
MAX_TRIANGLES = 2_000_000
"""A phone case has 0.7 million triangles, one around a large unfolded foldable about 1.3 million."""


class MeshError(Exception):
    pass


@dataclass(frozen=True)
class Mesh:
    vertices: np.ndarray
    triangles: np.ndarray

    def bounds(self) -> tuple[np.ndarray, np.ndarray]:
        used = self.vertices[self.triangles.ravel()]
        return used.min(axis=0), used.max(axis=0)

    def volume(self) -> float:
        """Signed: negative when the triangles are wound inwards."""
        a, b, c = (self.vertices[self.triangles[:, i]] for i in range(3))
        return float(np.einsum("ij,ij->i", a, np.cross(b, c)).sum() / 6)

    def area(self) -> float:
        a, b, c = (self.vertices[self.triangles[:, i]] for i in range(3))
        return float(np.linalg.norm(np.cross(b - a, c - a), axis=1).sum() / 2)

    def is_manifold_and_oriented(self) -> bool:
        """Every edge is used once in each direction."""
        a, b = self.triangles[:, [0, 1, 1, 2, 2, 0]].reshape(-1, 2).T.astype(np.int64)
        keys = np.sort(a * len(self.vertices) + b)
        if np.any(a == b) or np.any(keys[1:] == keys[:-1]):
            return False
        return bool(np.array_equal(np.sort(b * len(self.vertices) + a), keys))

    def is_one_shell(self) -> bool:
        return self.shells() == 1

    def shells(self) -> int:
        """Groups of triangles reached from each other across shared edges. Touching in a vertex does not connect."""
        ends = np.sort(self.triangles[:, [0, 1, 1, 2, 2, 0]].reshape(-1, 2), axis=1).astype(np.int64)
        keys = ends[:, 0] * len(self.vertices) + ends[:, 1]
        order = np.argsort(keys)
        owner = order // 3
        shared = keys[order][1:] == keys[order][:-1]
        a, b = owner[:-1][shared], owner[1:][shared]
        # Every triangle takes the lowest label of its neighbours until none changes.
        labels = np.arange(len(self.triangles))
        while np.any(labels[a] != labels[b]):
            lowest = np.minimum(labels[a], labels[b])
            np.minimum.at(labels, labels[a], lowest)
            np.minimum.at(labels, labels[b], lowest)
            labels = labels[labels]
        return len(np.unique(labels))

    def contains(self, point) -> bool:
        """Winding number of the surface around the point (sum of solid angles); robust for rays along edges."""
        a, b, c = (self.vertices[self.triangles[:, i]] - np.asarray(point, dtype=float) for i in range(3))
        la, lb, lc = (np.linalg.norm(v, axis=1) for v in (a, b, c))
        numerator = np.einsum("ij,ij->i", a, np.cross(b, c))
        denominator = (
            la * lb * lc
            + np.einsum("ij,ij->i", a, b) * lc
            + np.einsum("ij,ij->i", b, c) * la
            + np.einsum("ij,ij->i", c, a) * lb
        )
        winding = np.arctan2(numerator, denominator).sum() / (2 * np.pi)
        return bool(abs(winding) > 0.5)


def _limit_triangles(count: int) -> None:
    if count > MAX_TRIANGLES:
        raise MeshError(f"more than {MAX_TRIANGLES} triangles")


def read_stl(data: bytes) -> Mesh:
    """Binary STL; vertices with identical coordinates are one vertex."""
    if len(data) < 84 or len(data) != 84 + 50 * struct.unpack_from("<I", data, 80)[0] or len(data) == 84:
        raise MeshError("not a complete binary STL")
    _limit_triangles((len(data) - 84) // 50)
    record = np.dtype([("normal", "<f4", 3), ("corners", "<f4", (3, 3)), ("attributes", "<u2")])
    corners = np.frombuffer(data, dtype=record, offset=84)["corners"].reshape(-1, 3).astype(float)
    if not np.isfinite(corners).all():
        raise MeshError("STL has non-finite coordinates")
    vertices, indices = np.unique(corners, axis=0, return_inverse=True)
    return Mesh(vertices, indices.reshape(-1, 3))


def read_3mf_package(data: bytes) -> str:
    """Check the zip and XML structure of a 3MF file and return the model's declared unit."""
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            if sum(info.file_size for info in archive.infolist()) > _MAX_UNPACKED_BYTES:
                raise MeshError("3MF unpacks to too much data")
            if archive.testzip() is not None:
                raise MeshError("3MF zip has a bad CRC")
            parts = {name: archive.read(name) for name in ("[Content_Types].xml", "_rels/.rels", _MODEL_PATH)}
        if any(b"<!DOCTYPE" in content for content in parts.values()):
            raise MeshError("3MF XML must not have a DTD")
        xml = {name: ElementTree.fromstring(content) for name, content in parts.items()}
    except (zipfile.BadZipFile, KeyError, ElementTree.ParseError) as error:
        raise MeshError(f"3MF package: {error}") from error
    if "/" + _MODEL_PATH not in [relationship.get("Target") for relationship in xml["_rels/.rels"]]:
        raise MeshError("3MF relationships do not point at the model")
    model = xml[_MODEL_PATH]
    if model.tag != _CORE + "model":
        raise MeshError("3MF model part has no core <model> root")
    return model.get("unit", "")


def read_3mf(data: bytes, count: int = 1) -> tuple[Mesh, bool]:
    """The `count` untransformed meshes of a 3MF file as lib3mf reads them, joined into one, and lib3mf's manifold
    verdict on all of them. The build must hold each mesh object exactly once."""
    try:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "mesh.3mf"
            path.write_bytes(data)
            model = get_wrapper().CreateModel()
            model.QueryReader("3mf").ReadFromFile(str(path))
        objects, items = model.GetMeshObjects(), model.GetBuildItems()
        if objects.Count() != count or items.Count() != count:
            raise MeshError(f"3MF must hold exactly {count} mesh object(s) and as many build items")
        referenced = []
        while items.MoveNext():
            if items.GetCurrent().HasObjectTransform():
                raise MeshError("3MF build item must not be transformed")
            referenced.append(items.GetCurrent().GetObjectResource().GetResourceID())
        meshes = []
        while objects.MoveNext():
            meshes.append(objects.GetCurrentMeshObject())
        # A components object could place transformed copies of a mesh: the build must be the meshes themselves.
        if sorted(referenced) != sorted(mesh.GetResourceID() for mesh in meshes):
            raise MeshError("3MF build item must reference the mesh object directly")
        _limit_triangles(sum(mesh.GetTriangleCount() for mesh in meshes))
        vertices, triangles, offset, manifold = [], [], 0, True
        for mesh in meshes:
            points = [list(v.Coordinates) for v in mesh.GetVertices()]
            corners = np.array([list(t.Indices) for t in mesh.GetTriangleIndices()], dtype=np.int64)
            if not len(corners):
                raise MeshError("3MF mesh is empty")
            vertices += points
            triangles.append(corners + offset)
            offset += len(points)
            manifold = manifold and mesh.IsManifoldAndOriented()
        return Mesh(np.array(vertices, dtype=float), np.concatenate(triangles)), manifold
    except MeshError:
        raise
    except Exception as error:  # lib3mf raises its own exception type for every malformed input
        raise MeshError(f"lib3mf cannot read the 3MF: {error}") from error
