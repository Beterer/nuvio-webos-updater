import test from "node:test";
import assert from "node:assert/strict";
import { compare } from "../tools/compare.mjs";

test("separates migration, timestamp, missing and changed fields", () => {
  const snapshot = (values) => ({ profile: "sample", signedIn: true, values });
  const a = snapshot({
    player: '{"nested":{"lang":"a"}}',
    layout: '{"columns":3}',
    tracks: '{"updatedAtMs":123}',
    removed: "false",
    same: '{"x":1,"y":2}',
    plain: "private-example",
  });
  const b = snapshot({
    player: '{"nested":{"lang":"b","added":1}}',
    layout: '{"columns":3,"label":true}',
    tracks: '{"updatedAtMs":456}',
    same: '{"y":2,"x":1}',
    plain: "another-example",
  });
  const report = compare(a, b, Object.keys(a.values));
  assert.deepEqual(report, {
    sameProfile: true,
    signedIn: true,
    groups: 6,
    missing: ["removed"],
    changed: ["player", "plain"],
    extended: ["layout"],
    metadataOnly: ["tracks"],
  });
  assert.doesNotMatch(JSON.stringify(report), /example|sample/);
});

test("reports profile switch and lost session", () => {
  const result = compare(
    { profile: "old", values: {} },
    { profile: "new", signedIn: false, values: {} },
    [],
  );
  assert.equal(result.sameProfile, false);
  assert.equal(result.signedIn, false);
});
