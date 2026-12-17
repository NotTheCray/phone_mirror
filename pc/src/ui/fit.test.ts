import { describe, expect, it } from "vitest";
import { fitToScreen, fitOnFormat } from "./fit";

const screen = { width: 1920, height: 1040 };

describe("fitToScreen", () => {
  it("portrait fills the screen height minus the title bar", () => {
    expect(fitToScreen(1080, 2340, screen)).toEqual({ width: 465, height: 1008 });
  });
  it("landscape is capped at 90 % of the screen width", () => {
    expect(fitToScreen(2340, 1080, screen)).toEqual({ width: 1728, height: 798 });
  });
});

describe("fitOnFormat", () => {
  it("refits to the screen when the phone rotates", () => {
    const r = fitOnFormat({ width: 465, height: 1008 }, 2340, 1080, screen);
    expect(r).toEqual({ width: 1728, height: 798, moved: true });
  });
  it("keeps the user's window height when only the quality changes", () => {
    const r = fitOnFormat({ width: 300, height: 650 }, 1080, 2340, screen);
    expect(r).toEqual({ width: 300, height: 650, moved: false });
  });
});
