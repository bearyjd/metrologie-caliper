package io.github.bearyjd.metrologie.core.model

/** JSON examples copied verbatim from docs/PROJECT_FORMAT.md section 13 and 8.2. */
internal object DocExamples {
    /** Verbatim from PROJECT_FORMAT.md (section 13). */
    const val RAW_FRAME: String = """{"session":"s-0007","seq":412,"channel":"00005020-0000-1000-8000-00805f9b34fb","kind":"NOTIFY","bytesHex":"c05b9503","stamp":{"bootId":"b-0042","bootNanos":9123456789012,"wall":"2026-12-06T14:03:11.482Z"},"meta":{}}"""
    /** Verbatim from PROJECT_FORMAT.md (section 13). */
    const val MANIFEST: String = """{
  "format": "metrologie-project",
  "formatVersion": "1.0",
  "kind": "project",
  "minReaderVersion": "1.0",
  "projectId": "p-01JEXAMPLE0PLATE0000000001",
  "title": "Bracket plate, 4 holes (example)",
  "createdAt": "2026-12-06T13:41:07Z",
  "createdBy": { "app": "metrologie-android", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": "Pixel 10 Pro Fold" },
  "lastWrittenBy": { "app": "metrologie-android", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": "Pixel 10 Pro Fold" },
  "forkedFrom": null,
  "units": { "angle": "deg", "length": "mm" },
  "synthetic": false,
  "ledgers": {
    "associations":     { "entries": 2,  "file": "ledgers/associations.jsonl",     "headHash": "b741e2c622605f391bd8a7611b9ee135d2438936c2802a80f9889b08c6315a07", "headSeq": 1 },
    "assumptions":      { "entries": 3,  "file": "ledgers/assumptions.jsonl",      "headHash": "4613623bbd44da59d49e69d3e4497fc94a300f9d1ed32d8236766524cda2ed18", "headSeq": 2 },
    "calibrations":     { "entries": 2,  "file": "ledgers/calibrations.jsonl",     "headHash": "8f57630fd40542ee9160be146605f865fab9069e0f5b1da5c599976153878ec7", "headSeq": 1 },
    "features":         { "entries": 6,  "file": "ledgers/features.jsonl",         "headHash": "35d7b5145de5a1ab8723ad81312b04a47a1251962cd9cca3a4acdcbb81a94d07", "headSeq": 5 },
    "measurements":     { "entries": 2,  "file": "ledgers/measurements.jsonl",     "headHash": "1d1ee9d76a27ca0a8058fc38ce374307e797437e800f22c5153768dcb4022ca7", "headSeq": 1 },
    "plan-decisions":   { "entries": 0,  "file": "ledgers/plan-decisions.jsonl",   "headHash": null, "headSeq": -1 },
    "project-events":   { "entries": 4,  "file": "ledgers/project-events.jsonl",   "headHash": "beea6e09637321c16ee91044b1b4d885fd8329529ec1345db5a5604ef0580fbf", "headSeq": 3 }
  },
  "files": [
    { "createdAt": "2026-12-06T13:52:40Z", "mediaType": "application/json", "path": "calibration/cal-camera-001.observations.json", "refs": ["calibrations:cal-camera-001"], "role": "calibration-observations", "sealed": true, "sha256": "2103149779e93f22b18db441b8540740f618868e0da3b775fc622ad3d69a8fb3", "size": 46211 },
    { "createdAt": "2026-12-06T13:58:02Z", "mediaType": "image/jpeg", "path": "photos/ph-0001.jpg", "refs": ["associations:*"], "role": "photo", "sealed": true, "sha256": "d64e26e1d25d2e43355e9fa2efde13b2744fba2d796f1eb0a7532094a5d709b7", "size": 4118733 },
    { "createdAt": "2026-12-06T13:58:02Z", "mediaType": "application/json", "path": "photos/ph-0001.capture.json", "refs": ["photos/ph-0001.jpg"], "role": "photo-meta", "sealed": true, "sha256": "493cf74402507821683653f67c30530259c22c45f01d929a03958412e540edf2", "size": 1534 },
    { "createdAt": "2026-12-06T14:03:11Z", "mediaType": "application/x-ndjson", "path": "raw/instr-sylvac-example/s-0007-0001.jsonl", "refs": ["measurements:*"], "role": "raw-log", "sealed": true, "sha256": "7379425977777b42849db598b17bce4ade45344becfb83d20471fbc816a85a95", "size": 1984 },
    { "createdAt": "2026-12-06T13:45:30Z", "mediaType": "application/json", "path": "templates/954e0fa9348385e8b1b9398921d55c9962b0b83a134dd8407ecaa4df75d39136.json", "refs": ["templates-instances:*"], "role": "template", "sealed": true, "sha256": "954e0fa9348385e8b1b9398921d55c9962b0b83a134dd8407ecaa4df75d39136", "size": 3877 }
  ],
  "derivedLayers": [],
  "redaction": null,
  "encryption": null,
  "extensions": {}
}"""
    /** Verbatim from PROJECT_FORMAT.md (section 13). */
    const val MEASUREMENT_ENTRY: String = """{
  "seq": 1,
  "prev": "f0b241ae6e7501932a554e3d734fbbc72e3066ddd60150dbec2ebb5b12a20f14",
  "entity": "measurement",
  "v": 1,
  "entityId": "m-01JEXAMPLE0READING00000002",
  "revision": 1,
  "op": "PUT",
  "at": { "bootId": "b-0042", "bootNanos": 9123470000000, "wall": "2026-12-06T14:03:11.496Z" },
  "actor": { "kind": "USER", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": "Pixel 10 Pro Fold", "jobId": null },
  "reason": null,
  "payload": {
    "id": "m-01JEXAMPLE0READING00000002",
    "revision": 1,
    "supersedes": null,
    "projectId": "p-01JEXAMPLE0PLATE0000000001",
    "sequence": 2,
    "source": "INSTRUMENT",
    "instrument": {
      "id": "instr-sylvac-example",
      "type": "CALIPER",
      "make": "Sylvac",
      "model": "S_Cal EVO BT (example)",
      "serial": "EXAMPLE-0001",
      "firmware": null,
      "driver": { "driverId": "sylvac", "protocolId": "sylvac.sds-sms/1", "decoderVersion": "0.0.0-example" },
      "transport": "BLE_GATT",
      "profileId": null
    },
    "quantity": "LENGTH",
    "contactMode": "OUTSIDE",
    "modeDeclaredBy": "PLAN",
    "instrumentMode": "NORMAL",
    "value": { "dimension": "LENGTH", "exact": "60.120" },
    "display": { "unit": "mm", "decimals": 2 },
    "resolution": { "dimension": "LENGTH", "exact": "0.01" },
    "uncertainty": {
      "standard": 0.0231,
      "effectiveDof": null,
      "terms": [
        { "name": "resolution", "type": "TYPE_B", "distribution": "RECTANGULAR", "parameter": 0.005, "standard": 0.00289, "source": "display step 0.01 mm" },
        { "name": "instrument MPE", "type": "TYPE_B", "distribution": "RECTANGULAR", "parameter": 0.03, "standard": 0.01732, "source": "PLACEHOLDER: unverified cheap-caliper class" },
        { "name": "technique: repeatability and jaw alignment", "type": "TYPE_B", "distribution": "NORMAL", "parameter": 0.015, "standard": 0.015, "source": "PLACEHOLDER" }
      ],
      "basis": "PLACEHOLDER",
      "modelVersion": "budget-0"
    },
    "calibrationRefs": [],
    "selfReport": null,
    "timing": {
      "received": { "bootId": "b-0042", "bootNanos": 9123456789012, "wall": "2026-12-06T14:03:11.482Z" },
      "instrumentTimestamp": null,
      "quality": "FINE",
      "latencyUsedMs": null,
      "alignment": "STATIC_WINDOW"
    },
    "captureMethod": "BUTTON_ON_INSTRUMENT",
    "confirmation": "CONFIRMED_BY_USER",
    "confirmedAt": { "bootId": "b-0042", "bootNanos": 9123470000000, "wall": "2026-12-06T14:03:11.496Z" },
    "confirmedBy": { "kind": "USER", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": null, "jobId": null },
    "raw": {
      "frameRefs": [ { "session": "s-0007", "seq": 412 } ],
      "decoderId": "sylvac.sds-sms/1",
      "decoderVersion": "0.0.0-example",
      "rawText": null
    },
    "spatial": {
      "objectFrame": { "type": "Board", "boardId": "board-a4-charuco-8x12" },
      "registration": { "state": "REGISTERED", "source": "FUSED", "residualPx": 0.41, "boardPoseSigma": { "transMm": 0.15, "rotDeg": 0.2 }, "boardId": "board-a4-charuco-8x12", "ageMs": 33, "intrinsicsRef": null },
      "cameraFromObject": {
        "transform": { "tMm": { "x": -12.4, "y": 8.1, "z": 312.7 }, "q": { "x": 0.0, "y": 0.0, "z": 0.0, "w": 1.0 } },
        "source": "MARKER_PNP", "covariance": null, "sigmaSummary": { "transMm": 0.15, "rotDeg": 0.2 },
        "ambiguityRatio": null,
        "stamp": { "bootId": "b-0042", "bootNanos": 9123440000000, "wall": "2026-12-06T14:03:11.466Z" },
        "intrinsicsRef": null, "tagIds": []
      },
      "window": { "windowMs": 500, "maxTranslationMm": 0.3, "maxRotationDeg": 0.1, "samples": 15 },
      "tagPose": null, "jawContactsMm": null, "worldEpoch": null
    },
    "conditions": { "temperatureC": null, "material": "6061 aluminium (stated by user)", "softPart": false, "note": null },
    "notes": null,
    "assumptions": []
  }
}"""
    /** Verbatim from PROJECT_FORMAT.md (section 13). */
    const val ASSOCIATION_ENTRY: String = """{
  "seq": 1, "prev": "<hash of association seq 0>", "entity": "association", "v": 1,
  "entityId": "a-01JEXAMPLE0ASSOC0000000002", "revision": 1, "op": "PUT",
  "at": { "bootId": "b-0042", "bootNanos": 9123470100000, "wall": "2026-12-06T14:03:11.497Z" },
  "actor": { "kind": "APP", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": null, "jobId": null },
  "reason": null,
  "payload": {
    "id": "a-01JEXAMPLE0ASSOC0000000002", "revision": 1, "supersedes": null,
    "measurementId": "m-01JEXAMPLE0READING00000002",
    "planItemId": "pi-9c1f0b7a", "techniqueId": "len_L",
    "featureId": "f-stock", "targets": [ { "templateInstance": "ti-0001", "name": "L" } ],
    "method": "PLANNED_ACTIVE",
    "candidates": [ { "planItemId": "pi-9c1f0b7a", "featureId": "f-stock", "score": 1.0, "mahalanobis": 0.06 } ],
    "registration": null,
    "decidedBy": { "kind": "APP", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": null, "jobId": null },
    "decidedAt": { "bootId": "b-0042", "bootNanos": 9123470100000, "wall": "2026-12-06T14:03:11.497Z" }
  }
}"""
}
