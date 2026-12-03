export type AdminSettingsPage = "general" | "accessibility" | "security";
export type AdminPageSize = 10 | 25 | 50 | 100;

export type AdminPreferences = {
  density: "comfortable" | "compact";
  reducedMotion: boolean;
  highContrast: boolean;
  contextualHelp: boolean;
  directoryPageSize: AdminPageSize;
};
