import { isDeepStrictEqual } from "node:util";

export function compare(before, current, keys) {
  const missing = [],
    changed = [],
    extended = [],
    metadataOnly = [];
  function describe(oldValue, newValue, field = "") {
    if (isDeepStrictEqual(oldValue, newValue)) return 0;
    if (
      field === "updatedAtMs" &&
      typeof oldValue === "number" &&
      typeof newValue === "number"
    )
      return 1;
    if (
      !oldValue ||
      !newValue ||
      typeof oldValue !== "object" ||
      typeof newValue !== "object" ||
      Array.isArray(oldValue) !== Array.isArray(newValue)
    )
      return 3;
    let kind = Object.keys(newValue).some((k) => !Object.hasOwn(oldValue, k))
      ? 2
      : 0;
    for (const k of Object.keys(oldValue)) {
      if (!Object.hasOwn(newValue, k)) return 3;
      kind = Math.max(kind, describe(oldValue[k], newValue[k], k));
    }
    return kind;
  }
  for (const k of keys) {
    if (!(k in before.values)) continue;
    if (!(k in current.values)) missing.push(k);
    else if (before.values[k] !== current.values[k]) {
      let kind = 3;
      try {
        kind = describe(
          JSON.parse(before.values[k]),
          JSON.parse(current.values[k]),
        );
      } catch {}
      if (kind) [null, metadataOnly, extended, changed][kind].push(k);
    }
  }
  return {
    sameProfile: before.profile === current.profile,
    signedIn: current.signedIn,
    groups: Object.keys(before.values).length,
    missing,
    changed,
    extended,
    metadataOnly,
  };
}
