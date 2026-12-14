# Review: M3 atelier (adversarial, read-only, 2026-12-14)

Disposition: all eight findings fixed in the follow-up commits on the M3 branch; one line under each. Line numbers refer to the reviewed revision.

1. **High — Native geometry parsing runs outside the sandbox.** `tools/atelier/atelier/build.py:117,239–241` and `tools/atelier/atelier/meshes.py:94–99`. The parent hands bundle-supplied 3MF bytes to lib3mf and reopens the child’s STEP with OpenCascade. Both calls run with the parent’s filesystem and network access and outside the child timeout. **Fix.** Put ZIP/XML validation, native parsing, and geometry checks in a bounded, networkless worker. Return a size-limited report to the parent.

   Disposition: Fixed. The parent parses only JSON; lib3mf, STL, STEP and all geometry checks run in a second sandboxed worker (`atelier/verify.py`), the script in the first; both have wall-time, CPU, address-space and file-size limits, and the parent reads a size-limited report.

2. **High — CI can pass with isolation entirely untested.** `tools/atelier/atelier/sandbox.py:55–62`, `tools/atelier/tests/test_sandbox.py:7,27`, and `.github/workflows/ci.yml:79–99`. When bubblewrap is absent or unusable, execution falls back to a normal subprocess and pytest skips the containment test. The job never requires `sandbox == "bwrap"`. **Fix.** Require a sandbox by default for external bundles. Run the required containment check on a runner with working user namespaces or in an equivalent isolated worker. Make any trusted-fixture fallback explicit.

   Disposition: Fixed. No sandbox means refusal unless `--allow-unsandboxed`; the isolation test no longer skips; CI installs bubblewrap, allows user namespaces and requires `sandbox == "bwrap"` in every report. The CI job itself has not yet run.

3. **Medium — The bundle path check races the file open.** `tools/atelier/atelier/bundle.py:61–74`. If another process can modify the bundle during loading, it can replace a checked directory entry between the symlink check and the read. The file-type and size checks have the same race. **Fix.** Open each component relative to a held directory descriptor with no symlink following. Use `fstat` and a bounded read on the final descriptor.

   Disposition: Fixed. `atelier/files.py` opens each component with `O_NOFOLLOW` relative to a held directory, then `fstat` and a bounded read.

4. **Medium — Output writes can follow links outside `--out`.** `tools/atelier/atelier/build.py:200–204,257`. Resolving the output directory leaves its child paths unchecked. A pre-existing link at a bundle-selected output filename can redirect an overwrite, and a dangling `consistency.json` link can survive cleanup and redirect the report write. **Fix.** Stage outputs in private files and atomically replace the destination entries relative to a held output directory descriptor.

   Disposition: Fixed. Outputs are staged under a random name with `O_EXCL` and renamed over the destination relative to a held `--out` directory; earlier outputs are removed the same way.

5. **Medium — 3MF checks a mesh resource that may differ from the actual build.** `tools/atelier/atelier/meshes.py:100–111`. A build item can reference a component assembly containing transformed instances of the sole mesh resource. The current check ignores those component transforms and validates the original mesh coordinates. **Fix.** Require the build item to directly reference the checked mesh resource, or resolve and validate the complete build geometry. [3MF Core Specification](https://github.com/3MFConsortium/spec_core/blob/master/3MF%20Core%20Specification.md)

   Disposition: Fixed. The build item must reference the checked mesh object itself and carry no transform; tested with identity and scaled component assemblies.

6. **Medium — Wrong geometry can pass every shape check.** `tools/atelier/atelier/build.py:106–114,135–149`. A closed, correctly wound block mesh with a 0.5 mm corner cut away at an unprobed corner retains its bounding box and stays well inside the 0.2% volume tolerance for the block fixture. The existing probes all miss the cut. **Fix.** Check bidirectional surface deviation against an independent template reference at the stated tolerance. For plate bores, check position, diameter, and through-depth.

   Disposition: Fixed. Each mesh triangle must lie on one face of the template (corners, edge midpoints, centre; bore walls included) and the surface area must match, which together with manifoldness covers both directions. Tested with a 0.5 mm corner cut that passes bounding box, volume and probes. BRep: area added.

7. **Medium — Per-file limits leave total memory and geometry work unbounded.** `tools/atelier/atelier/bundle.py:112–122`, `tools/atelier/atelier/allowlist.py:70–78,145–150`, and `tools/atelier/atelier/meshes.py:58–67`. The loader retains every listed file, the parent parses the whole script before the child timeout starts, and STL decoding can allocate several times the input size. **Fix.** Cap total bundle bytes, file count, script size and statement count, and mesh triangle count. Apply CPU and memory limits to the validation worker.

   Disposition: Fixed. Caps on file count, per-file and total bytes, header and script size, statements, hole points, 3MF unpacked size and triangle count; script parsing moved into the workers.

8. **Low — CI uploads geometry from failed checks.** `tools/atelier/atelier/build.py:234–241` and `.github/workflows/ci.yml:102–107`. STEP and 3MF are written before validation, and `if: always()` publishes them even when validation fails. **Fix.** Keep failure reports available, and publish geometry only after its checks pass.

   Disposition: Fixed. STEP and 3MF are written only when every check passes; a failed run leaves only `consistency.json`.
