import { describe, expect, it } from "vitest";
import { clearToken, readTheme, readToken, writeTheme, writeToken, type StartupStorage } from "./startupStorage";

class FakeStorage implements StartupStorage {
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
const blocked: StartupStorage = {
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

describe("readTheme", () => {
  it("is the stored theme", () => {
    const storage = new FakeStorage();
    storage.items.set("theme", "dark");
    expect(readTheme(storage, "light")).toBe("dark");
  });

  it("is the system theme when nothing is stored", () => {
    expect(readTheme(new FakeStorage(), "dark")).toBe("dark");
  });

  it("is the system theme when the stored value isn't a theme", () => {
    const storage = new FakeStorage();
    storage.items.set("theme", "sepia");
    expect(readTheme(storage, "light")).toBe("light");
  });

  it("is the system theme when storage throws", () => {
    expect(readTheme(blocked, "dark")).toBe("dark");
    expect(readTheme(blocked, "light")).toBe("light");
  });
});

describe("writeTheme", () => {
  it("keeps the theme for the next start-up", () => {
    const storage = new FakeStorage();
    writeTheme(storage, "dark");
    expect(readTheme(storage, "light")).toBe("dark");
  });

  it("drops the write when storage throws", () => {
    expect(() => writeTheme(blocked, "dark")).not.toThrow();
  });
});

describe("readToken", () => {
  it("is the stored token", () => {
    const storage = new FakeStorage();
    storage.items.set("token", "jwt");
    expect(readToken(storage)).toBe("jwt");
  });

  it("is null when nothing is stored", () => {
    expect(readToken(new FakeStorage())).toBeNull();
  });

  it("is null when storage throws", () => {
    expect(readToken(blocked)).toBeNull();
  });
});

describe("writeToken and clearToken", () => {
  it("keep and drop the token", () => {
    const storage = new FakeStorage();
    writeToken(storage, "jwt");
    expect(readToken(storage)).toBe("jwt");
    clearToken(storage);
    expect(readToken(storage)).toBeNull();
  });

  it("don't throw when storage throws", () => {
    expect(() => writeToken(blocked, "jwt")).not.toThrow();
    expect(() => clearToken(blocked)).not.toThrow();
  });
});
