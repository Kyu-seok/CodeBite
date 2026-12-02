import { describe, expect, it } from "vitest";
import { readItem, removeItem, writeItem, type KeyValueStorage } from "./guardedStorage";

class FakeStorage implements KeyValueStorage {
  items = new Map<string, string>();
  getItem(key: string) {
    return this.items.get(key) ?? null;
  }
  setItem(key: string, value: string) {
    this.items.set(key, value);
  }
  removeItem(key: string) {
    this.items.delete(key);
  }
}

/** A browser that blocks site data: every access throws. */
const blocked: KeyValueStorage = {
  getItem: () => {
    throw new DOMException("The operation is insecure.", "SecurityError");
  },
  setItem: () => {
    throw new DOMException("The operation is insecure.", "SecurityError");
  },
  removeItem: () => {
    throw new DOMException("The operation is insecure.", "SecurityError");
  },
};

describe("guarded storage", () => {
  it("reads, writes and removes through working storage", () => {
    const storage = new FakeStorage();
    expect(readItem(storage, "k")).toBeNull();
    expect(writeItem(storage, "k", "v")).toBe(true);
    expect(readItem(storage, "k")).toBe("v");
    removeItem(storage, "k");
    expect(readItem(storage, "k")).toBeNull();
  });

  it("never throws when storage is blocked: reads give null, writes report false", () => {
    expect(readItem(blocked, "k")).toBeNull();
    expect(writeItem(blocked, "k", "v")).toBe(false);
    expect(() => removeItem(blocked, "k")).not.toThrow();
  });
});
