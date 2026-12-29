import { describe, expect, it } from "vitest";
import { pickLanguage, textsFor } from "./i18n";

describe("i18n", () => {
  it("uses German for every German locale", () => {
    expect(pickLanguage("de")).toBe("de");
    expect(pickLanguage("de-AT")).toBe("de");
  });

  it("falls back to English", () => {
    expect(pickLanguage("en-US")).toBe("en");
    expect(pickLanguage("fr-FR")).toBe("en");
    expect(pickLanguage("")).toBe("en");
  });

  it("keeps the phone name placeholder in every language", () => {
    for (const l of ["en", "de"]) expect(textsFor(l).pairNamed).toContain("{name}");
  });
});
