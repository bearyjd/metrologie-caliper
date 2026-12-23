# SYNTHETIC replay logs

**Every file here is SYNTHETIC.** No caliper, phone or part produced them. `FakeInstrument` wrote the frames from the made-up
2x2 plate of the session tests (`Rig.truth`), pressing its button in the order the planner asked; each frame carries
`"meta":{"origin":"SYNTHETIC"}`, so a replayed project is marked synthetic (I-14). They test that replay is deterministic and
that a changed byte is noticed. They are not recorded data and say nothing about accuracy or about how a real Sylvac behaves.

| File | Content |
|---|---|
| `synthetic-plate-2x2.jsonl` | 13 button frames, no mistakes |
| `synthetic-plate-2x2-retake.jsonl` | the same readings with one wrong one (frame 3, 4.42 for 4.02) that the user retakes: replay with `--retake synthetic-plate-2x2-retake#3` |

The logs follow the planner's order. If the planner's order changes, the replay reports unused or mismatched captures and the
tests fail; the logs then have to be made again.

## Replaying a log

```sh
./gradlew :session:replayLog --args="--template plate_rect_holes --nx 2 --ny 2 path/to/session-0001.jsonl"
```

Give the raw segments (`raw/<instrumentId>/<session>-NNNN.jsonl`) of one instrument in the order they were recorded. A raw log
does not record the user's decisions or the declared jaw mode: every capture that the session binds to the active item without
attention is confirmed, `--retake`, `--leave` and `--confirm <session>#<seq>` override that for one frame, and the jaw declared is
the one the active item asks for (ASSUMED). Typed readings and corrections are not frames, so they are not replayed. Sylvac frames
only.

The output carries the SHA-256 of the replayed frames. Parameters and readings need not move when a byte changes (a live
sample inside a stable window, a space before a value), so compare the digest to tell two logs apart.

Problems include frames that gave nothing: an empty payload, a channel the decoder does not handle, a button or response
line that is unfinished or is not a reading. A log that gives no reading at all is refused. The exit code is 0 for a clean
replay, 1 when problems are listed, 2 when the log is refused.
