import { Fragment, useCallback, useEffect, useRef, useState } from "react";
import {
  AlertCircle,
  Activity,
  Download,
  HardDrive,
  Images,
  ArrowDownUp,
  ArrowRight,
  ArrowUp,
  PanelLeftClose,
  PanelLeftOpen,
  CheckCircle2,
  LoaderCircle,
  LogOut,
  Menu,
  RefreshCw,
  Search,
  ShieldCheck,
  Users,
  X,
} from "lucide-react";
import { Brand } from "@/components/Brand";
import { AdminNavigationIcon, type AdminNavigationIconName } from "@/components/AdminNavigationIcon";
import AuditLogsPage from "@/pages/AuditLogsPage";
import AdminSecurityWorkspace from "@/pages/AdminSecurityWorkspace";
import AdminSettingsWorkspace from "@/pages/AdminSettingsWorkspace";
import AdminNotificationCenter from "@/pages/AdminNotificationCenter";
import type { AdminPageSize, AdminPreferences, AdminSettingsPage } from "@/pages/adminSettingsTypes";
import AdminAccountSessions from "@/components/AdminAccountSessions";
import AdminAccountLifecycleControl from "@/components/AdminAccountLifecycleControl";
import AdminRecoveryEvidence from "@/components/AdminRecoveryEvidence";
import AdminAttachmentInventory from "@/components/AdminAttachmentInventory";
import {
  getAdminAnalyticsSummary,
  getMyAdminNotifications,
  markMyAdminNotificationRead,
  getAdminInvestigationEventsPage,
  getAdminUsersPage,
  getMyProfile,
  setAdminUserRole,
} from "@/lib/supabase";
import type {
  AdminAnalyticsSummary,
  AdminInboxNotification,
  AdminInvestigationEvent,
  AdminManagedRole,
  AdminUser,
  TacruProfile,
} from "@/lib/supabase";
import "./AdminConsole.css";
import "./AdminResolution.css";
import "./AdminPageComposition.css";

type AdminConsoleProps = {
  profile: TacruProfile;
  onSignOut: () => void;
};

type RoleFilter = "all" | AdminManagedRole | "admin";
type AdminSection = "overview" | "users" | "audit" | "security" | "recovery" | "settings";

type AdminContinuityPage = "recovery" | "attachments";


const DEFAULT_ADMIN_PREFERENCES: AdminPreferences = {
  density: "comfortable",
  reducedMotion: false,
  highContrast: false,
  contextualHelp: true,
  directoryPageSize: 25,
};

const ADMIN_PREFERENCES_KEY = "tacresq.admin.preferences.v1";
const ADMIN_SIDEBAR_COLLAPSED_KEY = "tacresq.admin.sidebar-collapsed.v1";

function readAdminSidebarCollapsed() {
  try {
    return window.localStorage.getItem(ADMIN_SIDEBAR_COLLAPSED_KEY) === "true";
  } catch {
    return false;
  }
}

function readAdminPreferences(): AdminPreferences {
  try {
    const stored = window.localStorage.getItem(ADMIN_PREFERENCES_KEY);
    if (!stored) return DEFAULT_ADMIN_PREFERENCES;
    const parsed = JSON.parse(stored) as Partial<AdminPreferences>;
    return {
      density: parsed.density === "compact" ? "compact" : "comfortable",
      reducedMotion: parsed.reducedMotion === true,
      highContrast: parsed.highContrast === true,
      contextualHelp: parsed.contextualHelp !== false,
      directoryPageSize: parsed.directoryPageSize === 10 || parsed.directoryPageSize === 25 || parsed.directoryPageSize === 50 || parsed.directoryPageSize === 100
        ? parsed.directoryPageSize
        : 25,
    };
  } catch {
    return DEFAULT_ADMIN_PREFERENCES;
  }
}

const adminSections: { id: AdminSection; label: string; icon: AdminNavigationIconName }[] = [
  { id: "overview", label: "Overview", icon: "overview" },
  { id: "users", label: "Users & roles", icon: "users" },
  { id: "audit", label: "System logs", icon: "audit" },
  { id: "security", label: "Security", icon: "security" },
  { id: "settings", label: "Settings", icon: "settings" },
];
const roleOptions: AdminManagedRole[] = ["requester", "responder", "driver", "dispatcher"];

function resolveSettingsPage(search: string): AdminSettingsPage {
  const page = new URLSearchParams(search).get("adminSettings");
  return ["general", "accessibility"].includes(page ?? "") ? page as AdminSettingsPage : "general";
}

function resolveAdminSection(search: string): AdminSection {
  const params = new URLSearchParams(search);
  const route = params.get("adminPage") ?? "overview";
  if (route === "audit-logs") return "audit";
  // Preserve old bookmarks by moving the former Settings → Sign-in & security URL to Security.
  if (route === "settings" && params.get("adminSettings") === "security") return "security";
  return ["overview", "users", "audit", "security", "settings"].includes(route) ? route as AdminSection : "overview";
}

function displayRole(role: string) {
  return role.charAt(0).toUpperCase() + role.slice(1);
}

function getManilaAnalyticsRange(days: 7 | 30 | 90, now = new Date()) {
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: "Asia/Manila",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(now);
  const part = (type: string) => parts.find((item) => item.type === type)?.value ?? "";
  const year = Number(part("year"));
  const month = Number(part("month"));
  const day = Number(part("day"));
  // Manila uses UTC+08:00. Start at local midnight and include today plus
  // the preceding days so daily buckets align with the database calendar.
  const from = new Date(Date.UTC(year, month - 1, day - (days - 1), 0, 0, 0) - 8 * 60 * 60 * 1000);
  return { from: from.toISOString(), to: now.toISOString() };
}

function getManilaTodayRange(now = new Date()) {
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: "Asia/Manila",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(now);
  const part = (type: string) => parts.find((item) => item.type === type)?.value ?? "";
  const year = Number(part("year"));
  const month = Number(part("month"));
  const day = Number(part("day"));
  const from = new Date(Date.UTC(year, month - 1, day, 0, 0, 0) - 8 * 60 * 60 * 1000);
  const date = year + "-" + String(month).padStart(2, "0") + "-" + String(day).padStart(2, "0");
  return { from: from.toISOString(), to: now.toISOString(), date };
}

function formatManilaDateTime(value: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "Asia/Manila",
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
}

function formatAnalyticsDay(value: string) {
  const date = new Date(value + "T00:00:00Z");
  if (Number.isNaN(date.getTime())) return value;
  // The RPC returns Manila calendar-day buckets. Format the date-only value
  // in UTC so a browser in another timezone cannot shift it to the prior day.
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "UTC",
    month: "short",
    day: "numeric",
  }).format(date);
}


function getAnalyticsStatusSegments(summary: AdminAnalyticsSummary) {
  const segments = [
    { label: "Pending", value: summary.pending, color: "#d69a62" },
    { label: "Active", value: summary.active, color: "#6f9b96" },
    { label: "Resolved", value: summary.resolved, color: "#7eaa8d" },
    { label: "Cancelled", value: summary.cancelled, color: "#c78378" },
  ];
  const classified = segments.reduce((total, segment) => total + segment.value, 0);
  const unclassified = Math.max(0, summary.total_requests - classified);
  if (unclassified > 0) segments.push({ label: "Other / unclassified", value: unclassified, color: "#a5aaa3" });
  return segments;
}

function buildDailyRequestTrend(summary: AdminAnalyticsSummary) {
  const values = summary.daily_requests;
  const maximum = Math.max(1, ...values.map((point) => point.requests));
  const left = 28;
  const right = 692;
  const baseline = 166;
  const top = 20;
  const points = values.map((point, index) => ({
    day: point.day,
    requests: point.requests,
    x: values.length <= 1 ? (left + right) / 2 : left + (index / (values.length - 1)) * (right - left),
    y: baseline - (point.requests / maximum) * (baseline - top),
  }));
  const polyline = points.map((point) => point.x + "," + point.y).join(" ");
  const areaPath = points.length
    ? "M " + left + " " + baseline + " L " + points.map((point) => point.x + " " + point.y).join(" L ") + " L " + right + " " + baseline + " Z"
    : "";
  const labelIndexes = [...new Set([0, Math.floor((values.length - 1) / 2), values.length - 1])];
  const labels = labelIndexes
    .map((index) => values[index])
    .filter((point): point is (typeof values)[number] => point !== undefined);
  return { points, maximum, polyline, areaPath, labels };
}

function formatDate(value: string | null | undefined) {
  if (!value) return "Time unavailable";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat("en-PH", { timeZone: "Asia/Manila", dateStyle: "medium", timeStyle: "short" }).format(date);
}

function initials(name: string) {
  return name.trim().split(/\s+/).slice(0, 2).map((part) => part[0]?.toUpperCase() ?? "").join("") || "A";
}

function escapeSpreadsheetText(value: string) {
  // CSV quoting protects delimiters, not spreadsheet formula evaluation.
  // Prefix potentially executable text (including after leading whitespace)
  // with an apostrophe before applying normal CSV quote escaping.
  return /^[\s\u0000-\u001f]*[=+@-]/.test(value) ? "'" + value : value;
}

function exportAnalyticsCsv(summary: AdminAnalyticsSummary) {
  const rows: (string | number)[][] = [
    ["TACResQ incident performance report"],
    ["Reporting timezone", summary.reporting_timezone],
    ["Period start", summary.period_start],
    ["Period end", summary.period_end],
    [],
    ["Metric", "Value"],
    ["Total requests", summary.total_requests],
    ["Pending", summary.pending],
    ["Active", summary.active],
    ["Resolved", summary.resolved],
    ["Cancelled", summary.cancelled],
    ["Other / unclassified", Math.max(0, summary.total_requests - summary.pending - summary.active - summary.resolved - summary.cancelled)],
    ["Average assignment minutes", summary.average_assignment_minutes ?? "Not available"],
    ["Median assignment minutes", summary.median_assignment_minutes ?? "Not available"],
    ["Requests with assignment time", summary.assigned_request_count],
    [],
    ["Daily request volume"],
    ["Date", "Requests"],
    ...summary.daily_requests.map((point) => [point.day, point.requests]),
  ];
  const csv = "\uFEFF" + rows.map((row) =>
    row.map((value) => { const cell = typeof value === "string" ? escapeSpreadsheetText(value) : String(value); return '"' + cell.replaceAll('"', '""') + '"'; }).join(",")
  ).join("\r\n");
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8;" });
  const objectUrl = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = objectUrl;
  link.download = "tacresq-incident-report-" + summary.period_start.slice(0, 10) + "-" + summary.period_end.slice(0, 10) + ".csv";
  link.hidden = true;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
  return link.download;
}

export default function AdminConsole({ profile, onSignOut }: AdminConsoleProps) {
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [directoryError, setDirectoryError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [roleToast, setRoleToast] = useState<{ type: "success" | "error"; message: string } | null>(null);
  const [notifications, setNotifications] = useState<AdminInboxNotification[]>([]);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [notificationsLoading, setNotificationsLoading] = useState(false);
  const [notificationsError, setNotificationsError] = useState<string | null>(null);
  const [notificationActionId, setNotificationActionId] = useState<number | null>(null);
  const unreadNotificationCount = notifications.reduce((count, item) => count + (item.read_at === null ? 1 : 0), 0);
  const refreshNotifications = useCallback(async () => {
    setNotificationsLoading(true);
    setNotificationsError(null);
    try {
      setNotifications(await getMyAdminNotifications(50));
    } catch {
      setNotificationsError("Notifications couldn't be loaded.");
    } finally {
      setNotificationsLoading(false);
    }
  }, []);
  const markNotificationRead = useCallback(async (notificationId: number) => {
    setNotificationActionId(notificationId);
    setNotificationsError(null);
    try {
      const updated = await markMyAdminNotificationRead(notificationId);
      if (!updated) {
        await refreshNotifications();
        return;
      }
      setNotifications((current) => current.map((item) => item.id === notificationId
        ? { ...item, read_at: new Date().toISOString() }
        : item));
    } catch {
      setNotificationsError("Couldn't update this notification.");
    } finally {
      setNotificationActionId(null);
    }
  }, [refreshNotifications]);

  const handleNotificationOpenChange = useCallback((nextOpen: boolean) => {
    setNotificationsOpen(nextOpen);
    if (nextOpen) void refreshNotifications();
  }, [refreshNotifications]);

  useEffect(() => {
    void refreshNotifications();
    const interval = window.setInterval(() => { void refreshNotifications(); }, 60000);
    return () => window.clearInterval(interval);
  }, [refreshNotifications]);

  const [todayActivityEvents, setTodayActivityEvents] = useState<AdminInvestigationEvent[]>([]);
  const [todayActivityCount, setTodayActivityCount] = useState<number | null>(null);
  const [todayActivityLoading, setTodayActivityLoading] = useState(false);
  const [todayActivityError, setTodayActivityError] = useState<string | null>(null);
  const [todayActivityLoadedAt, setTodayActivityLoadedAt] = useState<string | null>(null);
  const todayActivityRequest = useRef(0);
  const [overviewAccountCount, setOverviewAccountCount] = useState<number | null>(null);
  const [overviewAccountLoading, setOverviewAccountLoading] = useState(false);
  const [overviewAccountError, setOverviewAccountError] = useState<string | null>(null);
  const overviewAccountRequest = useRef(0);
  const roleToastTimer = useRef<number | null>(null);

  useEffect(() => {
    if (!roleToast) return;
    if (roleToastTimer.current !== null) window.clearTimeout(roleToastTimer.current);
    roleToastTimer.current = window.setTimeout(() => {
      roleToastTimer.current = null;
      setRoleToast(null);
    }, 5000);
    return () => {
      if (roleToastTimer.current !== null) window.clearTimeout(roleToastTimer.current);
      roleToastTimer.current = null;
    };
  }, [roleToast]);

  function pauseRoleToastDismissal() {
    if (roleToastTimer.current !== null) window.clearTimeout(roleToastTimer.current);
    roleToastTimer.current = null;
  }

  function resumeRoleToastDismissal() {
    if (!roleToast) return;
    if (roleToastTimer.current !== null) window.clearTimeout(roleToastTimer.current);
    roleToastTimer.current = window.setTimeout(() => {
      roleToastTimer.current = null;
      setRoleToast(null);
    }, 5000);
  }
  const [query, setQuery] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const [roleFilter, setRoleFilter] = useState<RoleFilter>("all");
  const directorySearchRef = useRef<HTMLInputElement>(null);
  useEffect(() => {
    const timer = window.setTimeout(() => {
      setPage(0);
      setDebouncedQuery(query.trim());
    }, 250);
    return () => window.clearTimeout(timer);
  }, [query]);
  const [activeSection, setActiveSection] = useState<AdminSection>(() => resolveAdminSection(window.location.search));
  const [continuityPage, setContinuityPage] = useState<AdminContinuityPage>(() => new URLSearchParams(window.location.search).get("adminPage") === "attachments" ? "attachments" : "recovery");
  const refreshOverviewAccountCount = useCallback(async () => {
    const requestId = ++overviewAccountRequest.current;
    setOverviewAccountLoading(true);
    setOverviewAccountError(null);
    try {
      // The Overview count is intentionally independent of the directory's
      // current search, role filter, page, and page size.
      const result = await getAdminUsersPage(1, 0, "", "all");
      if (requestId !== overviewAccountRequest.current) return;
      setOverviewAccountCount(result.total_count);
    } catch {
      if (requestId !== overviewAccountRequest.current) return;
      setOverviewAccountCount(null);
      setOverviewAccountError("The total account count is unavailable.");
    } finally {
      if (requestId === overviewAccountRequest.current) setOverviewAccountLoading(false);
    }
  }, []);

  useEffect(() => {
    if (activeSection !== "overview") {
      overviewAccountRequest.current += 1;
      setOverviewAccountLoading(false);
      return;
    }
    void refreshOverviewAccountCount();
    return () => {
      overviewAccountRequest.current += 1;
    };
  }, [activeSection, refreshOverviewAccountCount]);

  const refreshTodayActivity = useCallback(async () => {
    const requestId = ++todayActivityRequest.current;
    setTodayActivityLoading(true);
    setTodayActivityError(null);
    setTodayActivityEvents([]);
    setTodayActivityCount(null);
    setTodayActivityLoadedAt(null);
    try {
      const range = getManilaTodayRange();
      // The protected investigation RPC returns an exact total_count over its
      // approved event sources; limit=5 bounds the preview without counting
      // only the displayed rows.
      const result = await getAdminInvestigationEventsPage(
        5, 0, "", "all", "all", range.from, range.to, null, null, null
      );
      if (requestId !== todayActivityRequest.current) return;
      setTodayActivityEvents(result.events);
      setTodayActivityCount(result.total_count);
      setTodayActivityLoadedAt(new Date().toISOString());
    } catch {
      if (requestId !== todayActivityRequest.current) return;
      setTodayActivityEvents([]);
      setTodayActivityCount(null);
      setTodayActivityError("Today's recorded activity is unavailable. Check Admin access and connection, then retry.");
    } finally {
      if (requestId === todayActivityRequest.current) setTodayActivityLoading(false);
    }
  }, []);

  useEffect(() => {
    if (activeSection !== "overview") {
      todayActivityRequest.current += 1;
      setTodayActivityLoading(false);
      setTodayActivityEvents([]);
      setTodayActivityCount(null);
      setTodayActivityError(null);
      setTodayActivityLoadedAt(null);
      return;
    }
    void refreshTodayActivity();
    return () => {
      todayActivityRequest.current += 1;
    };
  }, [activeSection, refreshTodayActivity]);

  const [sidebarCollapsed, setSidebarCollapsed] = useState(() => readAdminSidebarCollapsed());
  const [mobileSidebarOpen, setMobileSidebarOpen] = useState(false);
  const mobileSidebarTriggerRef = useRef<HTMLButtonElement>(null);
  const mobileSidebarCloseRef = useRef<HTMLButtonElement>(null);
  const mobileSidebarRef = useRef<HTMLElement>(null);
  const sidebarCollapseRef = useRef<HTMLButtonElement>(null);
  const previousSidebarCollapsedRef = useRef(sidebarCollapsed);

  useEffect(() => {
    if (previousSidebarCollapsedRef.current !== sidebarCollapsed && window.matchMedia("(min-width: 901px)").matches) {
      sidebarCollapseRef.current?.focus();
    }
    previousSidebarCollapsedRef.current = sidebarCollapsed;
  }, [sidebarCollapsed]);

  useEffect(() => {
    try {
      window.localStorage.setItem(ADMIN_SIDEBAR_COLLAPSED_KEY, String(sidebarCollapsed));
    } catch {
      // The layout remains usable when browser storage is unavailable.
    }
  }, [sidebarCollapsed]);

  useEffect(() => {
    if (!mobileSidebarOpen) return;
    const closeWhenDesktop = () => {
      if (!window.matchMedia("(min-width: 901px)").matches) return;
      setMobileSidebarOpen(false);
      sidebarCollapseRef.current?.focus();
    };
    window.addEventListener("resize", closeWhenDesktop);
    return () => window.removeEventListener("resize", closeWhenDesktop);
  }, [mobileSidebarOpen]);

  useEffect(() => {
    if (!mobileSidebarOpen) return;
    const previousBodyOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    mobileSidebarCloseRef.current?.focus();
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        setMobileSidebarOpen(false);
        (mobileSidebarOpen ? mobileSidebarTriggerRef.current : sidebarCollapseRef.current)?.focus();
        return;
      }
      if (event.key !== "Tab") return;
      const focusable = Array.from(mobileSidebarRef.current?.querySelectorAll<HTMLElement>('a[href], button:not([disabled]), [tabindex]:not([tabindex="-1"])') ?? []).filter((element) => element.getClientRects().length > 0);
      if (focusable.length === 0) {
        event.preventDefault();
        return;
      }
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    document.addEventListener("keydown", closeOnEscape);
    return () => {
      document.removeEventListener("keydown", closeOnEscape);
      document.body.style.overflow = previousBodyOverflow;
    };
  }, [mobileSidebarOpen]);
  const [settingsPage, setSettingsPage] = useState<AdminSettingsPage>(() => resolveSettingsPage(window.location.search));
  const adminHeadingRef = useRef<HTMLHeadingElement>(null);
  const previousAdminLocation = useRef({ section: activeSection, settingsPage, continuityPage });
  useEffect(() => {
    const previous = previousAdminLocation.current;
    const locationChanged = previous.section !== activeSection ||
      (activeSection === "settings" && previous.settingsPage !== settingsPage) ||
      (activeSection === "recovery" && previous.continuityPage !== continuityPage);
    previousAdminLocation.current = { section: activeSection, settingsPage, continuityPage };
    if (locationChanged) adminHeadingRef.current?.focus();
  }, [activeSection, settingsPage, continuityPage]);
  const [preferences, setPreferences] = useState<AdminPreferences>(() => readAdminPreferences());
  const [savedPreferences, setSavedPreferences] = useState<AdminPreferences>(() => readAdminPreferences());
  const [preferencesError, setPreferencesError] = useState<string | null>(null);
  const preferencesDirty = JSON.stringify(preferences) !== JSON.stringify(savedPreferences);

  // Keep browser-local workspace preferences coherent across multiple Admin
  // tabs. Never overwrite an unsaved edit in this tab with another tab's save.
  useEffect(() => {
    const syncPreferences = (event: StorageEvent) => {
      if (event.key !== ADMIN_PREFERENCES_KEY && event.key !== null) return;
      let next = DEFAULT_ADMIN_PREFERENCES;
      if (event.newValue !== null) {
        try {
          const parsed = JSON.parse(event.newValue) as Partial<AdminPreferences>;
          next = {
            density: parsed.density === "compact" ? "compact" : "comfortable",
            reducedMotion: parsed.reducedMotion === true,
            highContrast: parsed.highContrast === true,
            contextualHelp: parsed.contextualHelp !== false,
            directoryPageSize: parsed.directoryPageSize === 10 || parsed.directoryPageSize === 25 || parsed.directoryPageSize === 50 || parsed.directoryPageSize === 100
              ? parsed.directoryPageSize
              : DEFAULT_ADMIN_PREFERENCES.directoryPageSize,
          };
        } catch {
          setPreferencesError("Another Admin tab stored invalid display preferences. Your current settings were kept.");
          return;
        }
      }
      if (preferencesDirty) {
        setPreferencesError("Display preferences changed in another Admin tab. Save your edits to overwrite them, or reload this page to use the other tab's saved settings.");
        return;
      }
      setPreferences(next);
      setSavedPreferences(next);
      setPageSize(next.directoryPageSize);
      setPage(0);
      setPreferencesError(null);
      setNotice("Display preferences were synchronized from another Admin tab.");
    };
    window.addEventListener("storage", syncPreferences);
    return () => window.removeEventListener("storage", syncPreferences);
  }, [preferencesDirty]);

  function confirmDiscardPreferenceChanges() {
    if (!preferencesDirty) return true;
    const discard = window.confirm("You have unsaved Admin display preferences. Leave this page and discard those changes?");
    if (!discard) return false;
    // Restore the last saved browser-local values immediately. Otherwise the
    // warning would say "discard" while the unsaved preview remained in state
    // and reappeared when the operator returned to Settings.
    setPreferences(savedPreferences);
    if (preferences.directoryPageSize !== savedPreferences.directoryPageSize) {
      setPageSize(savedPreferences.directoryPageSize);
      setPage(0);
    }
    setPreferencesError(null);
    return true;
  }

  useEffect(() => {
    if (!preferencesDirty) return;
    const warnBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", warnBeforeUnload);
    return () => window.removeEventListener("beforeunload", warnBeforeUnload);
  }, [preferencesDirty]);

  function savePreferences() {
    try {
      window.localStorage.setItem(ADMIN_PREFERENCES_KEY, JSON.stringify(preferences));
      setSavedPreferences(preferences);
      setPreferencesError(null);
      setNotice("Your Admin display preferences were saved on this device.");
    } catch {
      setPreferencesError("Preferences could not be saved in this browser. Check its storage settings and try again.");
    }
  }

  function resetPreferences() {
    setPreferences(DEFAULT_ADMIN_PREFERENCES);
    setPageSize(DEFAULT_ADMIN_PREFERENCES.directoryPageSize);
    setPage(0);
    setPreferencesError(null);
  }

  function reloadAnalyticsReport(days: 7 | 30 | 90 = analyticsDays) {
    // Invalidate the previous report synchronously on user intent, rather than
    // waiting for the effect to run after paint.
    setAnalyticsDays(days);
    setAnalytics(null);
    setAnalyticsLoadedAt(null);
    setAnalyticsError(null);
    setAnalyticsExportNotice(null);
    setAnalyticsLoading(true);
    setAnalyticsRefreshVersion((version) => version + 1);
  }

  function closeMobileSidebar(restoreFocus = false) {
    setMobileSidebarOpen(false);
    if (restoreFocus && window.matchMedia("(max-width: 900px)").matches) {
      mobileSidebarTriggerRef.current?.focus();
    }
  }

  function navigateToSettingsPage(page: AdminSettingsPage) {
    if ((activeSection !== "settings" || page !== settingsPage) && !confirmDiscardPreferenceChanges()) return;
    closeMobileSidebar(true);
    setActiveSection("settings");
    setSettingsPage(page);
    const url = new URL(window.location.href);
    if (url.searchParams.get("adminPage") !== "settings" || url.searchParams.get("adminSettings") !== page || url.searchParams.has("auditFrom") || url.searchParams.has("auditTo") || url.searchParams.has("auditQuery")) {
      url.searchParams.set("adminPage", "settings");
      url.searchParams.set("adminSettings", page);
      url.searchParams.delete("auditFrom");
      url.searchParams.delete("auditTo");
      url.searchParams.delete("auditQuery");
      window.history.pushState({}, "", url.toString());
    }
  }

  function navigateToContinuityPage(page: AdminContinuityPage) {
    if (activeSection !== "recovery" && !confirmDiscardPreferenceChanges()) return;
    closeMobileSidebar(true);
    setActiveSection("recovery");
    setContinuityPage(page);
    const url = new URL(window.location.href);
    url.searchParams.set("adminPage", page);
    url.searchParams.delete("adminSettings");
    url.searchParams.delete("auditFrom");
    url.searchParams.delete("auditTo");
    url.searchParams.delete("auditQuery");
    window.history.pushState({}, "", url.toString());
  }

  function navigateToSection(section: AdminSection, auditQuery?: string) {
    if (section !== activeSection && !confirmDiscardPreferenceChanges()) return;
    closeMobileSidebar(true);
    setActiveSection(section);
    const url = new URL(window.location.href);
    const route = section === "audit" ? "audit-logs" : section;
    const currentSettingsPage = url.searchParams.get("adminSettings");
    if (url.searchParams.get("adminPage") !== route) url.searchParams.set("adminPage", route);
    if (section !== "settings") {
      url.searchParams.delete("adminSettings");
    } else if (!currentSettingsPage) {
      url.searchParams.set("adminSettings", "general");
    }
    if (section !== "audit") {
      url.searchParams.delete("auditFrom");
      url.searchParams.delete("auditTo");
      url.searchParams.delete("auditQuery");
    } else if (auditQuery !== undefined) {
      url.searchParams.set("auditQuery", auditQuery);
    }
    if (url.toString() !== window.location.href) {
      window.history.pushState({}, "", url.toString());
    }
  }

  function navigateToTodayActivityLog() {
    if (activeSection !== "audit" && !confirmDiscardPreferenceChanges()) return;
    closeMobileSidebar(true);
    const range = getManilaTodayRange();
    setActiveSection("audit");
    const url = new URL(window.location.href);
    url.searchParams.set("adminPage", "audit-logs");
    url.searchParams.set("auditFrom", range.date);
    url.searchParams.set("auditTo", range.date);
    url.searchParams.delete("auditQuery");
    url.searchParams.delete("adminSettings");
    window.history.pushState({}, "", url.toString());
  }

  // Keep the selected admin view in sync with browser Back/Forward navigation.
  useEffect(() => {
    const syncSectionFromLocation = () => {
      // Browser Back/Forward bypasses the in-app navigation handlers. Apply
      // the same discard guard before changing the visible workspace.
      if (preferencesDirty && !confirmDiscardPreferenceChanges()) {
        const currentUrl = new URL(window.location.href);
        currentUrl.searchParams.set("adminPage", activeSection === "audit" ? "audit-logs" : activeSection);
        if (activeSection === "settings") currentUrl.searchParams.set("adminSettings", settingsPage);
        else currentUrl.searchParams.delete("adminSettings");
        window.history.pushState({}, "", currentUrl.toString());
        return;
      }
      setMobileSidebarOpen(false);
      document.getElementById("admin-workspace-main")?.focus();
      setActiveSection(resolveAdminSection(window.location.search));
      setSettingsPage(resolveSettingsPage(window.location.search));
      setContinuityPage(new URLSearchParams(window.location.search).get("adminPage") === "attachments" ? "attachments" : "recovery");
    };
    window.addEventListener("popstate", syncSectionFromLocation);
    return () => window.removeEventListener("popstate", syncSectionFromLocation);
  }, [activeSection, settingsPage, continuityPage, preferencesDirty, confirmDiscardPreferenceChanges]);

  const [analytics, setAnalytics] = useState<AdminAnalyticsSummary | null>(null);
  const [analyticsLoading, setAnalyticsLoading] = useState(false);
  const [analyticsError, setAnalyticsError] = useState<string | null>(null);
  const [analyticsLoadedAt, setAnalyticsLoadedAt] = useState<string | null>(null);
  const [analyticsExportNotice, setAnalyticsExportNotice] = useState<string | null>(null);
  const [analyticsDays, setAnalyticsDays] = useState<7 | 30 | 90>(30);
  const [analyticsRefreshVersion, setAnalyticsRefreshVersion] = useState(0);

  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<AdminPageSize>(() => readAdminPreferences().directoryPageSize);
  const [totalUsers, setTotalUsers] = useState(0);
  const [directoryLoadedAt, setDirectoryLoadedAt] = useState<string | null>(null);
  const [directoryResultsKey, setDirectoryResultsKey] = useState<string | null>(null);
  const [target, setTarget] = useState<AdminUser | null>(null);
  const [expandedAccountId, setExpandedAccountId] = useState<number | null>(null);
  const [accountActivityAccountId, setAccountActivityAccountId] = useState<number | null>(null);
  const [accountActivityEvents, setAccountActivityEvents] = useState<AdminInvestigationEvent[]>([]);
  const [accountActivityLoading, setAccountActivityLoading] = useState(false);
  const [accountActivityError, setAccountActivityError] = useState<string | null>(null);
  const [accountActivityLoadingMore, setAccountActivityLoadingMore] = useState(false);
  const [accountActivityHasMore, setAccountActivityHasMore] = useState(false);
  const accountActivityOffsets = useRef({ actor: 0, target: 0 });
  const accountActivityRequestVersion = useRef(0);
  const [nextRole, setNextRole] = useState<AdminManagedRole>("requester");
  const [reason, setReason] = useState("");
  const [saving, setSaving] = useState(false);
  const roleChangeInFlight = useRef(false);
  const modalRoot = useRef<HTMLDivElement>(null);
  const previousFocus = useRef<HTMLElement | null>(null);
  const requestVersion = useRef(0);
  const [showBackToTop, setShowBackToTop] = useState(false);

  // Provide a predictable shortcut to the account search without intercepting
  // keystrokes while the operator is editing another control.
  useEffect(() => {
    const focusDirectorySearch = (event: KeyboardEvent) => {
      if (activeSection !== "users" || target ||
          event.key !== "/" || event.altKey || event.ctrlKey || event.metaKey) return;
      const element = event.target;
      if (element instanceof HTMLElement &&
          (element.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(element.tagName))) return;
      event.preventDefault();
      directorySearchRef.current?.focus();
      directorySearchRef.current?.select();
    };
    document.addEventListener("keydown", focusDirectorySearch);
    return () => document.removeEventListener("keydown", focusDirectorySearch);
  }, [activeSection, target]);

  // Long Admin pages retain a quick, keyboard-accessible route back to the
  // workspace header. Respect the operator's reduced-motion preference.
  useEffect(() => {
    const updateScrollPosition = () => setShowBackToTop(window.scrollY > 480);
    updateScrollPosition();
    window.addEventListener("scroll", updateScrollPosition, { passive: true });
    return () => window.removeEventListener("scroll", updateScrollPosition);
  }, []);

  // Return keyboard focus to the control that opened the role-change dialog.
  useEffect(() => {
    if (target) return;
    const trigger = previousFocus.current;
    if (trigger?.isConnected) trigger.focus();
    previousFocus.current = null;
  }, [target]);

  useEffect(() => {
    if (!target) return;
    const root = modalRoot.current;
    // Keep the page behind the privileged dialog from scrolling on touch or
    // wheel input; restore the exact prior body style when the dialog closes.
    const previousBodyOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const getFocusable = () => Array.from(root?.querySelectorAll<HTMLElement>("button:not([disabled]), select:not([disabled]), textarea:not([disabled]), input:not([disabled]), [tabindex]:not([tabindex='-1'])") ?? []);
    getFocusable()[0]?.focus();
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape" && !saving) {
        setTarget(null);
        
        return;
      }
      if (event.key !== "Tab") return;
      const focusable = getFocusable();
      if (!focusable.length) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      // Keep keyboard navigation inside the modal even if focus was moved
      // outside it programmatically or by an unexpected browser interaction.
      if (!root?.contains(document.activeElement)) {
        event.preventDefault();
        (event.shiftKey ? last : first).focus();
        return;
      }
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("keydown", onKeyDown);
      document.body.style.overflow = previousBodyOverflow;
    };
  }, [target, saving]);

  async function loadAccountActivity(user: AdminUser) {
    const requestId = ++accountActivityRequestVersion.current;
    setAccountActivityAccountId(user.id);
    setAccountActivityEvents([]);
    setAccountActivityError(null);
    setAccountActivityLoading(true);
    setAccountActivityLoadingMore(false);
    setAccountActivityHasMore(false);
    accountActivityOffsets.current = { actor: 0, target: 0 };
    try {
      // The existing investigation RPC requires Admin TOTP/AAL2. Query both
      // actor and target dimensions so the timeline includes events performed
      // by this profile as well as events affecting it.
      const [asActor, asTarget] = await Promise.all([
        // Fetch ten from each dimension before merging. Five per side could
        // return fewer than the ten newest unique events when the two result
        // sets overlap heavily.
        getAdminInvestigationEventsPage(10, 0, "", "all", "all", null, null, user.id, null, null),
        getAdminInvestigationEventsPage(10, 0, "", "all", "all", null, null, null, user.id, null),
      ]);
      if (requestId !== accountActivityRequestVersion.current) return;
      accountActivityOffsets.current = { actor: asActor.events.length, target: asTarget.events.length };
      setAccountActivityHasMore(asActor.total_count > asActor.events.length || asTarget.total_count > asTarget.events.length);
      const uniqueEvents = new Map<string, AdminInvestigationEvent>();
      for (const event of [...asActor.events, ...asTarget.events]) {
        uniqueEvents.set(event.event_id, event);
      }
      setAccountActivityEvents(
        [...uniqueEvents.values()]
          .sort((left, right) => Date.parse(right.occurred_at) - Date.parse(left.occurred_at)),
      );
    } catch {
      if (requestId !== accountActivityRequestVersion.current) return;
      setAccountActivityEvents([]);
      setAccountActivityError("Activity is unavailable. Check Admin access or connection, then retry.");
    } finally {
      if (requestId === accountActivityRequestVersion.current) setAccountActivityLoading(false);
    }
  }

  async function loadMoreAccountActivity(userId: number) {
    if (accountActivityLoadingMore || !accountActivityHasMore || accountActivityAccountId !== userId) return;
    const requestId = ++accountActivityRequestVersion.current;
    const { actor, target } = accountActivityOffsets.current;
    setAccountActivityLoadingMore(true);
    setAccountActivityError(null);
    try {
      const [asActor, asTarget] = await Promise.all([
        getAdminInvestigationEventsPage(10, actor, "", "all", "all", null, null, userId, null, null),
        getAdminInvestigationEventsPage(10, target, "", "all", "all", null, null, null, userId, null),
      ]);
      if (requestId !== accountActivityRequestVersion.current) return;
      const actorNextOffset = actor + asActor.events.length;
      const targetNextOffset = target + asTarget.events.length;
      accountActivityOffsets.current = { actor: actorNextOffset, target: targetNextOffset };
      const hasMoreActor = asActor.total_count > actorNextOffset;
      const hasMoreTarget = asTarget.total_count > targetNextOffset;
      const madeProgress = asActor.events.length > 0 || asTarget.events.length > 0;
      // Offset pages are not a frozen snapshot. If both source reads return
      // empty pages while their totals still advertise more rows (for example,
      // after concurrent deletions), stop paging instead of offering an
      // endless button that repeatedly requests the same offsets.
      setAccountActivityHasMore(madeProgress && (hasMoreActor || hasMoreTarget));
      if (!madeProgress && (hasMoreActor || hasMoreTarget)) {
        setAccountActivityError("No older rows were returned. Refresh the activity timeline and try again.");
      }
      setAccountActivityEvents((current) => {
        const merged = new Map(current.map((event) => [event.event_id, event]));
        for (const event of [...asActor.events, ...asTarget.events]) merged.set(event.event_id, event);
        return [...merged.values()].sort((left, right) => Date.parse(right.occurred_at) - Date.parse(left.occurred_at));
      });
    } catch {
      if (requestId === accountActivityRequestVersion.current) setAccountActivityError("Older activity could not be loaded. Refresh and retry.");
    } finally {
      if (requestId === accountActivityRequestVersion.current) setAccountActivityLoadingMore(false);
    }
  }

  function toggleAccountActivity(user: AdminUser) {
    if (accountActivityAccountId === user.id) {
      accountActivityRequestVersion.current += 1;
      setAccountActivityAccountId(null);
      setAccountActivityEvents([]);
      setAccountActivityError(null);
      setAccountActivityLoading(false);
      setAccountActivityLoadingMore(false);
      setAccountActivityHasMore(false);
      accountActivityOffsets.current = { actor: 0, target: 0 };
      return;
    }
    void loadAccountActivity(user);
  }

  useEffect(() => {
    if (accountActivityAccountId === null || expandedAccountId === accountActivityAccountId) return;
    accountActivityRequestVersion.current += 1;
    setAccountActivityAccountId(null);
    setAccountActivityEvents([]);
    setAccountActivityError(null);
    setAccountActivityLoading(false);
    setAccountActivityLoadingMore(false);
    setAccountActivityHasMore(false);
    accountActivityOffsets.current = { actor: 0, target: 0 };
  }, [expandedAccountId, accountActivityAccountId]);



  const refresh = useCallback(async () => {
    const requestId = ++requestVersion.current;
    setRefreshing(true);
    setError(null);
    setDirectoryError(null);
    // The previous retrieval timestamp belongs to the old page/filter set.
    // Clear it until this request succeeds so it cannot be mistaken for the
    // freshness of the results currently being requested.
    setDirectoryLoadedAt(null);
    setDirectoryResultsKey(null);
    // Do not leave accounts from the previous page or filter visible while
    // the next protected directory request is pending.
    setUsers([]);
    setTotalUsers(0);
    setExpandedAccountId(null);
    if (activeSection !== "users") {
      setLoading(false);
      setRefreshing(false);
      return;
    }
    try {
      const userPage = await getAdminUsersPage(pageSize, page * pageSize, debouncedQuery, roleFilter);
      if (requestId !== requestVersion.current) return;
      // Record every successful directory response, including a response that
      // requires moving pagination back after the account count shrinks.
      // The underlying account set can shrink while an administrator is on a
      // later page (for example, after another admin changes/removes records).
      // Move to the last valid page instead of presenting a false empty result.
      if (page > 0 && page * pageSize >= userPage.total_count) {
        setTotalUsers(userPage.total_count);
        setUsers([]);
        setPage(Math.max(0, Math.ceil(userPage.total_count / pageSize) - 1));
        return;
      }
      setDirectoryLoadedAt(new Date().toISOString());
      setDirectoryResultsKey(JSON.stringify([page, pageSize, debouncedQuery, roleFilter]));
      setUsers(userPage.users);
      setTotalUsers(userPage.total_count);
    } catch {
      if (requestId !== requestVersion.current) return;
      // Never keep privileged data visible after an authorization or connection failure.
      setUsers([]);
      setTotalUsers(0);
      setDirectoryLoadedAt(null);
      setDirectoryResultsKey(null);
      const message = "The Admin directory could not be loaded. Check Admin access and connection, then retry.";
      setDirectoryError(message);
      setError(message);
    } finally {
      if (requestId === requestVersion.current) {
        setLoading(false);
        setRefreshing(false);
      }
    }
  }, [activeSection, page, pageSize, debouncedQuery, roleFilter]);

  useEffect(() => { void refresh(); }, [refresh]);

  useEffect(() => {
    if (activeSection !== "overview") return;
    let active = true;
    const range = getManilaAnalyticsRange(analyticsDays);
    setAnalyticsLoading(true);
    setAnalyticsError(null);
    setAnalytics(null);
    setAnalyticsLoadedAt(null);
    setAnalyticsExportNotice(null);
    void getAdminAnalyticsSummary(range.from, range.to)
      .then((result) => { if (active) { setAnalytics(result); setAnalyticsLoadedAt(new Date().toISOString()); } })
      .catch((cause: unknown) => {
        if (!active) return;
        setAnalytics(null);
        setAnalyticsError("Analytics could not be loaded. Check your access and connection, then retry.");
      })
      .finally(() => { if (active) setAnalyticsLoading(false); });
    return () => { active = false; };
  }, [activeSection, analyticsDays, analyticsRefreshVersion]);

  // Admin privileges can be revoked outside this browser session. Revalidate
  // when the console is visible and periodically while it remains open; a
  // successful profile response with a different role immediately signs out.
  useEffect(() => {
    let checking = false;
    const verifyCurrentRole = async () => {
      if (checking || document.visibilityState === "hidden") return;
      checking = true;
      try {
        const currentProfile = await getMyProfile();
        if (currentProfile.role !== "admin") {
          setUsers([]);
          setTarget(null);
          setError("Administrator access has been revoked. Sign in again with an authorized account.");
          onSignOut();
        }
      } catch {
        // A transient network failure is not proof that the role was revoked.
        // Protected RPCs still enforce authorization for every privileged action.
      } finally {
        checking = false;
      }
    };
    const interval = window.setInterval(() => { void verifyCurrentRole(); }, 60_000);
    document.addEventListener("visibilitychange", verifyCurrentRole);
    return () => {
      window.clearInterval(interval);
      document.removeEventListener("visibilitychange", verifyCurrentRole);
    };
  }, [onSignOut]);

  // Resolve the pending state before deriving visible results. Keeping this
  // declaration first avoids a temporal-dead-zone error during initial render.
  const directoryRequestKey = JSON.stringify([page, pageSize, debouncedQuery, roleFilter]);
  const directoryFilterPending = query.trim() !== debouncedQuery || directoryResultsKey !== directoryRequestKey;
  const hasDirectoryFilters = query.trim().length > 0 || roleFilter !== "all";
  // Never display a previous page, role, or search result while a different
  // protected directory request is pending, including the render before its effect runs.
  const filteredUsers = directoryFilterPending ? [] : users;

  function openRoleChange(user: AdminUser) {
    if (user.role === "admin") return;
    previousFocus.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    setTarget(user);
    setNextRole(user.role);
    setReason("");
    setError(null);
    setNotice(null);
    setRoleToast(null);
  }

  async function confirmRoleChange() {
    if (!target || saving || roleChangeInFlight.current || target.role === "admin") return;
    if (reason.trim().length < 10 || reason.trim().length > 500) {
      setRoleToast({ type: "error", message: "Enter an audit reason between 10 and 500 characters." });
      return;
    }
    if (nextRole === target.role) {
      setRoleToast({ type: "error", message: "Choose a different role before saving." });
      return;
    }
    roleChangeInFlight.current = true;
    setSaving(true);
    setError(null);
    setNotice(null);
    setRoleToast(null);
    try {
      // Re-read this exact account immediately before mutation. The dialog may
      // have remained open while another administrator changed the account.
      const latestPage = await getAdminUsersPage(100, 0, String(target.id), "all");
      const latestTarget = latestPage.users.find((user) => user.id === target.id);
      if (!latestTarget || latestTarget.role !== target.role
          || latestTarget.account_status !== target.account_status) {
        setTarget(null);
        setReason("");
        await refresh();
        setRoleToast({ type: "error", message: !latestTarget
          ? "This account is no longer available in the directory. Refresh the results and review the account before trying again."
          : "This account's role or status changed while the confirmation dialog was open. The requested change was not submitted. Review the refreshed account before trying again." });
        return;
      }
      const changed = await setAdminUserRole(target.id, nextRole, reason.trim());
      setRoleToast({ type: "success", message: changed.name + "'s role changed from " + displayRole(changed.old_role) + " to " + displayRole(changed.role) + ". The action was recorded in the audit log." });
      setTarget(null);
      setReason("");
      await refresh();
    } catch {
      setRoleToast({ type: "error", message: "The role change could not be saved. Refresh the directory and retry if the role is unchanged." });
    } finally {
      roleChangeInFlight.current = false;
      setSaving(false);
    }
  }

  const activeSectionIcon = adminSections.find((section) => section.id === activeSection)?.icon ?? "overview";
  const analyticsStatusSegments = analytics ? getAnalyticsStatusSegments(analytics) : [];
  const dailyTrend = analytics ? buildDailyRequestTrend(analytics) : null;
  const assignmentMaximum = analytics
    ? Math.max(1, analytics.average_assignment_minutes ?? 0, analytics.median_assignment_minutes ?? 0)
    : 1;

  return (
    <div className={"admin-shell" + (sidebarCollapsed ? " admin-shell--sidebar-collapsed" : "") + (preferences.density === "compact" ? " admin-shell--compact" : "") + (preferences.reducedMotion ? " admin-shell--reduced-motion" : "") + (preferences.highContrast ? " admin-shell--high-contrast" : "") + (!preferences.contextualHelp ? " admin-shell--hide-context-help" : "")}>
      <a className="admin-skip-link" href="#admin-workspace-main">Skip to admin content</a>
      <div className="admin-toast-region" aria-atomic="true">
        {roleToast && (
          <div className={"admin-toast admin-toast--" + roleToast.type} role={roleToast.type === "error" ? "alert" : "status"} onMouseEnter={pauseRoleToastDismissal} onMouseLeave={resumeRoleToastDismissal} onFocusCapture={pauseRoleToastDismissal} onBlurCapture={resumeRoleToastDismissal}>
            <span>{roleToast.message}</span>
            <button type="button" aria-label="Dismiss notification" onClick={() => setRoleToast(null)}><X size={15} /></button>
          </div>
        )}
      </div>
      <aside ref={mobileSidebarRef} id="admin-primary-sidebar" className={"admin-sidebar" + (mobileSidebarOpen ? " admin-sidebar--mobile-open" : "")} role={mobileSidebarOpen ? "dialog" : undefined} aria-modal={mobileSidebarOpen ? true : undefined} aria-label="Primary navigation">
        <div className="admin-sidebar__header">
          <Brand inverse />
          <button
            ref={sidebarCollapseRef}
            className="admin-sidebar-toggle"
            type="button"
            aria-label={sidebarCollapsed ? "Expand navigation" : "Collapse navigation"}
            title={sidebarCollapsed ? "Expand navigation" : "Collapse navigation"}
            aria-controls="admin-primary-sidebar"
            aria-expanded={!sidebarCollapsed}
            onClick={() => {
              setSidebarCollapsed((collapsed) => !collapsed);
            }}
          >
            {sidebarCollapsed ? <PanelLeftOpen size={17} aria-hidden="true" /> : <PanelLeftClose size={17} aria-hidden="true" />}
          </button>
          <button ref={mobileSidebarCloseRef} className="admin-mobile-sidebar-close" type="button" aria-label="Close navigation" onClick={() => closeMobileSidebar(true)}>
            <X size={19} aria-hidden="true" />
          </button>
        </div>
        <nav className="admin-navigation" aria-label="Admin sections">
          {adminSections.map(({ id, label, icon }, index) => (
            <div className="admin-nav-entry" key={id}>
              {index === 0 && <div className="admin-navigation__group-label">WORKSPACE</div>}
              {index === 1 && <div className="admin-navigation__group-label admin-navigation__group-label--spaced">GOVERNANCE</div>}
              {index === 2 && <div className="admin-navigation__group-label admin-navigation__group-label--spaced">PRIVACY</div>}
              {index === 5 && <div className="admin-navigation__group-label admin-navigation__group-label--spaced">PREFERENCES</div>}
              <button type="button" className={"admin-nav-item" + (activeSection === id ? " admin-nav-item--active" : "")} aria-label={label} title={sidebarCollapsed ? label : undefined} aria-current={activeSection === id ? "page" : undefined} onClick={() => navigateToSection(id)}>
                <AdminNavigationIcon name={icon} size={17} /><span>{label}</span>
              </button>
            </div>
          ))}
        </nav>
        <div className="admin-sidebar__bottom">
          <div className="admin-sidebar__version">TACRESQ · PRIVILEGED ACCESS</div>
        </div>
      </aside>
      {mobileSidebarOpen && <button className="admin-sidebar-backdrop" type="button" aria-label="Close navigation" tabIndex={-1} onClick={() => closeMobileSidebar(true)} />}

      <main className="admin-main" id="admin-workspace-main" tabIndex={-1}>
        <header className="admin-topbar" aria-label="Admin header">
          <div className="admin-topbar__leading">
            <button
              ref={mobileSidebarTriggerRef}
              className="admin-mobile-sidebar-toggle"
              type="button"
              aria-label="Open navigation"
              aria-expanded={mobileSidebarOpen}
              aria-controls="admin-primary-sidebar"
              onClick={() => setMobileSidebarOpen(true)}
            >
              <Menu size={19} aria-hidden="true" />
            </button>
            <nav className="admin-breadcrumb" aria-label="Breadcrumb">
              <span>TACRESQ</span><b aria-hidden="true">/</b><span>ADMIN</span><b aria-hidden="true">/</b>
              <strong aria-current="page">{adminSections.find((section) => section.id === activeSection)?.label ?? "Overview"}</strong>
            </nav>
          </div>
          <div className="admin-topbar__right">
            <AdminNotificationCenter
              notifications={notifications}
              unreadCount={unreadNotificationCount}
              open={notificationsOpen}
              loading={notificationsLoading}
              error={notificationsError}
              actionId={notificationActionId}
              onOpenChange={handleNotificationOpenChange}
              onRefresh={() => void refreshNotifications()}
              onMarkRead={(id) => void markNotificationRead(id)}
            />
            <div className="admin-user">
              <span className="admin-avatar">{initials(profile.name)}</span>
              <span><strong aria-label={profile.name} title={profile.name}>{profile.name}</strong><small>Administrator</small></span>
            </div>
            <button className="admin-signout" type="button" onClick={onSignOut}><LogOut size={17} /><span>Sign out</span></button>
          </div>
        </header>

        <div className="admin-workspace">
          <div className={"admin-heading" + (activeSection === "settings" ? " admin-heading--settings" : "")}>
            <div className="admin-heading__identity">
              <span className="admin-heading__icon"><AdminNavigationIcon name={activeSectionIcon} size={22} /></span>
              <div>
                <p className="admin-eyebrow">ADMINISTRATION</p>
                <h1 ref={adminHeadingRef} tabIndex={-1}>{adminSections.find((section) => section.id === activeSection)?.label ?? "Overview"}</h1>
              </div>
            </div>
            {(activeSection === "overview" || activeSection === "users") && <button className="admin-refresh" type="button" onClick={() => {
              if (activeSection === "overview") {
                void Promise.all([refreshOverviewAccountCount(), refreshTodayActivity()]);
                reloadAnalyticsReport();
              } else {
                void refresh();
              }
            }} disabled={activeSection === "overview" ? overviewAccountLoading || todayActivityLoading || analyticsLoading : refreshing}>
              <RefreshCw size={16} className={activeSection === "overview" ? (overviewAccountLoading || todayActivityLoading || analyticsLoading ? "admin-spin" : "") : (refreshing ? "admin-spin" : "")} /> Refresh data
            </button>}
          </div>

          {error && (
            <div className="admin-banner admin-banner--error" role="alert">
              <AlertCircle size={17} />
              <span>{error}</span>
              <button type="button" aria-label="Dismiss error" onClick={() => setError(null)}><X size={15} /></button>
            </div>
          )}
          {notice && (
            <div className="admin-banner admin-banner--success" role="status">
              <CheckCircle2 size={17} />
              <span>{notice}</span>
              <button type="button" aria-label="Dismiss confirmation" onClick={() => setNotice(null)}><X size={15} /></button>
            </div>
          )}

          <div className="admin-overview-summary" hidden={activeSection !== "overview"}>
            <section className="admin-metrics" aria-label="Administration snapshot">
              <article><span>TOTAL ACCOUNTS</span><strong>{overviewAccountError ? "Unavailable" : overviewAccountLoading ? "Loading" : overviewAccountCount === null ? "—" : overviewAccountCount.toLocaleString()}</strong><small>All roles · independent of directory filters</small></article>
              <article><span>LOG RECORDS TODAY</span><strong>{todayActivityError ? "Unavailable" : todayActivityLoading ? "Loading" : todayActivityCount === null ? "—" : todayActivityCount.toLocaleString()}</strong><small>Recorded events · Manila time</small></article>
            </section>
          </div>
          <section className="admin-panel admin-overview-charts" aria-labelledby="admin-overview-charts-title" aria-busy={analyticsLoading} hidden={activeSection !== "overview"}>
            <div className="admin-panel__heading admin-overview-charts__heading">
              <div><p className="admin-eyebrow">REQUEST PERFORMANCE · ASIA/MANILA</p><h2 id="admin-overview-charts-title"><Activity size={18} aria-hidden="true" /> Operational trends</h2></div>
              <div className="admin-overview-charts__controls">
                <label className="admin-analytics-range"><span>Period</span><select value={analyticsDays} onChange={(event) => reloadAnalyticsReport(Number(event.target.value) as 7 | 30 | 90)} aria-label="Overview reporting period"><option value={7}>7 days</option><option value={30}>30 days</option><option value={90}>90 days</option></select></label>
                <button className="admin-refresh" type="button" onClick={() => { if (!analytics) return; try { const filename = exportAnalyticsCsv(analytics); setAnalyticsExportNotice("Export prepared: " + filename); } catch { setAnalyticsExportNotice("The CSV export could not be prepared. Try again or refresh the report."); } }} disabled={analyticsLoading || !analytics || Boolean(analyticsError)} aria-label="Export incident performance report as CSV"><Download size={14} /> Export</button>
                <span className="admin-data-freshness" data-state={analyticsError ? "error" : analyticsLoading ? "loading" : analyticsLoadedAt ? "success" : "empty"} role="status" aria-live="polite">{analyticsError ? "Unavailable" : analyticsLoading ? "Loading…" : analyticsLoadedAt ? "Updated " + formatManilaDateTime(analyticsLoadedAt) : "Not yet retrieved"}</span>
              </div>
            </div>
            {analyticsExportNotice && <p className="admin-analytics-export-notice" role="status" aria-live="polite">{analyticsExportNotice}</p>}
            {analyticsLoading ? (
              <div className="admin-empty" role="status"><LoaderCircle size={19} className="admin-spin" /> Loading operational trends…</div>
            ) : analyticsError ? (
              <div className="admin-health-unavailable" role="alert"><strong>Request metrics unavailable.</strong> {analyticsError}</div>
            ) : analytics ? (
              <>
                <div className="admin-overview-chart-summary"><span><strong>{analytics.total_requests.toLocaleString()}</strong> requests created in this period</span><small>{analytics.assigned_request_count.toLocaleString()} with a recorded first assignment</small></div>
                <div className="admin-overview-chart-grid">
                  <section className="admin-overview-chart admin-overview-chart--trend" aria-labelledby="admin-request-trend-title">
                    <div className="admin-overview-chart__title"><div><p className="admin-eyebrow">VOLUME · AREA / LINE</p><h3 id="admin-request-trend-title">Requests over time</h3></div><span>Daily totals</span></div>
                    {analytics.daily_requests.length === 0 ? <div className="admin-empty" role="status">No daily request data for this period.</div> : (
                      <>
                        <svg className="admin-overview-trend" viewBox="0 0 720 194" role="img" aria-label={"Daily request trend across " + analytics.daily_requests.length + " days; expand the daily values table for exact counts."}>
                          {[20, 68, 116, 166].map((y) => <line key={y} x1="28" x2="692" y1={y} y2={y} />)}
                          <text className="admin-overview-trend__axis-label" x="3" y="23">{dailyTrend?.maximum.toLocaleString() ?? ""}</text>
                          <text className="admin-overview-trend__axis-label" x="12" y="169">0</text>
                          <path className="admin-overview-trend__area" d={dailyTrend?.areaPath ?? ""} />
                          <polyline className="admin-overview-trend__line" points={dailyTrend?.polyline ?? ""} />
                          {dailyTrend?.points.map((point) => <circle key={point.day} cx={point.x} cy={point.y} r="3.5"><title>{point.day}: {point.requests} requests</title></circle>)}
                        </svg>
                        <div className="admin-overview-trend__labels">{dailyTrend?.labels.map((point) => <span key={point.day}>{formatAnalyticsDay(point.day)}</span>)}</div>
                        <details className="admin-analytics-data"><summary>View daily values</summary><div className="admin-analytics-data__table-wrap"><table><caption>Daily request counts for the selected Overview period</caption><thead><tr><th scope="col">Date</th><th scope="col">Requests</th></tr></thead><tbody>{analytics.daily_requests.map((point) => <tr key={point.day}><th scope="row">{point.day}</th><td>{point.requests.toLocaleString()}</td></tr>)}</tbody></table></div></details>
                      </>
                    )}
                  </section>
                  <section className="admin-overview-chart admin-overview-chart--status" aria-labelledby="admin-status-distribution-title">
                    <div className="admin-overview-chart__title"><div><p className="admin-eyebrow">COMPOSITION · DOUGHNUT</p><h3 id="admin-status-distribution-title">Request status mix</h3></div><span>Current status</span></div>
                    <p className="admin-overview-chart__description">Current status of requests created during the selected period; this is not a status-transition timeline. Unclassified remainder is shown separately.</p>
                    {analytics.total_requests === 0 ? <div className="admin-empty" role="status">No requests in this period.</div> : (
                      <div className="admin-overview-donut-layout">
                        <svg className="admin-overview-donut" viewBox="0 0 180 180" role="img" aria-label={analyticsStatusSegments.map((item) => item.label + ": " + item.value).join("; ")}>
                          <circle className="admin-overview-donut__track" cx="90" cy="90" r="62" />
                          {analyticsStatusSegments.map((item, index) => {
                            const circumference = 2 * Math.PI * 62;
                            const offset = analyticsStatusSegments.slice(0, index).reduce((sum, segment) => sum + segment.value, 0);
                            const length = item.value / analytics.total_requests * circumference;
                            return <circle key={item.label} cx="90" cy="90" r="62" fill="none" stroke={item.color} strokeWidth="19" strokeDasharray={length + " " + circumference} strokeDashoffset={-offset / analytics.total_requests * circumference} transform="rotate(-90 90 90)" />;
                          })}
                          <text className="admin-overview-donut__value" x="90" y="87" textAnchor="middle">{analytics.total_requests.toLocaleString()}</text>
                          <text className="admin-overview-donut__label" x="90" y="105" textAnchor="middle">REQUESTS</text>
                        </svg>
                        <ul className="admin-overview-donut__legend">{analyticsStatusSegments.map((item) => <li key={item.label}><span><i style={{ backgroundColor: item.color }} />{item.label}</span><div className="admin-overview-donut__legend-values"><strong>{item.value.toLocaleString()}</strong><small>{(item.value / analytics.total_requests * 100).toFixed(1)}%</small></div></li>)}</ul>
                      </div>
                    )}
                  </section>
                  <section className="admin-overview-chart admin-overview-chart--assignment" aria-labelledby="admin-assignment-time-title">
                    <div className="admin-overview-chart__title"><div><p className="admin-eyebrow">DISPATCH · COMPARISON BARS</p><h3 id="admin-assignment-time-title">Time to first assignment</h3></div><span>Minutes</span></div>
                    {analytics.assigned_request_count === 0 ? <div className="admin-empty" role="status">No requests with a recorded first-assignment time in this period.</div> : (
                      <div className="admin-overview-assignment-bars">
                        {[{ label: "Average", value: analytics.average_assignment_minutes }, { label: "Median", value: analytics.median_assignment_minutes }].map((item) => <div key={item.label} className="admin-overview-assignment-bars__row"><div><span>{item.label}</span><strong>{item.value === null ? "—" : item.value.toLocaleString() + " min"}</strong></div><div className="admin-overview-assignment-bars__track"><i style={{ width: (item.value === null ? 0 : item.value / assignmentMaximum * 100) + "%" }} /></div></div>)}
                        <p>Based on {analytics.assigned_request_count.toLocaleString()} requests with a recorded assignment timestamp.</p>
                      </div>
                    )}
                  </section>
                </div>
              </>
            ) : <div className="admin-empty" role="status">Request metrics have not been retrieved.</div>}
          </section>
          <div className="admin-overview-grid" aria-label="Overview workspace">
          <section className="admin-panel admin-overview-shortcuts" aria-labelledby="admin-overview-shortcuts-title" hidden={activeSection !== "overview"}>
            <div className="admin-panel__heading">
              <div><p className="admin-eyebrow">ADMIN WORKSPACES</p><h2 id="admin-overview-shortcuts-title">Quick access</h2></div>
            </div>
            <div className="admin-overview-shortcuts__grid">
              <button type="button" onClick={() => navigateToSection("users")} aria-label="Open Users & roles: review profiles, roles, and account access">
                <AdminNavigationIcon name="users" size={20} />
                <span><strong>Manage accounts</strong><small>Review profiles, roles, and account access</small></span>
                <ArrowRight size={16} aria-hidden="true" />
              </button>
              <button type="button" onClick={() => navigateToSection("audit")} aria-label="Open System logs: search recorded activity and events">
                <AdminNavigationIcon name="audit" size={20} />
                <span><strong>Investigate system logs</strong><small>Search recorded activity and events</small></span>
                <ArrowRight size={16} aria-hidden="true" />
              </button>
            </div>
          </section>
          <section className="admin-panel admin-overview-activity" aria-labelledby="admin-overview-activity-title" aria-busy={todayActivityLoading} hidden={activeSection !== "overview"}>
            <div className="admin-panel__heading">
              <div><p className="admin-eyebrow">TODAY · ASIA/MANILA</p><h2 id="admin-overview-activity-title"><AdminNavigationIcon name="audit" size={18} /> Recent recorded activity</h2></div>
              <div className="admin-overview-activity__actions">
                <span className="admin-data-freshness" data-state={todayActivityError ? "error" : todayActivityLoading ? "loading" : todayActivityLoadedAt ? "success" : "empty"} role="status" aria-live="polite">{todayActivityError ? "Unavailable" : todayActivityLoading ? "Loading…" : todayActivityLoadedAt ? "Updated " + formatManilaDateTime(todayActivityLoadedAt) : "Not yet retrieved"}</span>
                <button type="button" className="admin-refresh" onClick={() => void refreshTodayActivity()} disabled={todayActivityLoading}><RefreshCw size={14} className={todayActivityLoading ? "admin-spin" : ""} /> {todayActivityError ? "Retry" : "Refresh"}</button>
                <button type="button" className="admin-refresh" onClick={navigateToTodayActivityLog}>Open today’s logs</button>
              </div>
            </div>
            {todayActivityError ? (
              <div className="admin-health-unavailable" role="alert">Today's recorded activity could not be loaded. {todayActivityError}</div>
            ) : todayActivityLoading ? (
              <div className="admin-empty" role="status"><LoaderCircle size={17} className="admin-spin" /> Loading today's recorded activity…</div>
            ) : todayActivityEvents.length === 0 ? (
              <div className="admin-empty" role="status">{todayActivityCount === 0 ? "No matching records today." : "No recent log entries to display."}</div>
            ) : (
              <ol className="admin-overview-activity__list">
                {todayActivityEvents.map((event) => (
                  <li key={event.event_id}>
                    <div><strong>{event.summary}</strong><small>{event.actor_label}</small></div>
                    <time dateTime={event.occurred_at}>{formatManilaDateTime(event.occurred_at)}</time>
                  </li>
                ))}
              </ol>
            )}
          </section>


          </div>

          <section className="admin-panel" id="admin-user-management" aria-labelledby="admin-user-management-title" hidden={activeSection !== "users"}>
            <div className="admin-panel__heading">
              <div className="admin-panel__title-with-help"><div><p className="admin-eyebrow">IDENTITY &amp; ACCESS</p><h2 id="admin-user-management-title"><AdminNavigationIcon name="users" size={19} /> Account directory</h2></div></div>
              <span className="admin-count">{directoryError ? "Account results unavailable" : totalUsers === 0 ? "0 matching accounts" : (page * pageSize + 1) + "–" + Math.min((page + 1) * pageSize, totalUsers) + " of " + totalUsers + " matching"}</span>
            </div>
            <div className="admin-toolbar">
              <label className="admin-search"><Search size={16} aria-hidden="true" /><input ref={directorySearchRef} id="admin-directory-search" type="search" value={query} onChange={(event) => setQuery(event.target.value)} maxLength={120} placeholder="Search name, email or profile ID" aria-label="Search users" aria-controls="admin-account-directory-table" aria-describedby="admin-directory-status" /><kbd aria-hidden="true">/</kbd></label>
              <label className="admin-role-filter"><span>Role</span><select id="admin-directory-role-filter" value={roleFilter} onChange={(event) => { setPage(0); setRoleFilter(event.target.value as RoleFilter); }} aria-label="Filter users by role" aria-controls="admin-account-directory-table" aria-describedby="admin-directory-status"><option value="all">All roles</option><option value="requester">Requester</option><option value="responder">Responder</option><option value="driver">Driver</option><option value="dispatcher">Dispatcher</option><option value="admin">Admin</option></select></label>
              <label className="admin-page-size"><span>Rows</span><select id="admin-directory-page-size" value={pageSize} onChange={(event) => { const nextPageSize = Number(event.target.value) as AdminPageSize; setPage(0); setPageSize(nextPageSize); setPreferences((current) => ({ ...current, directoryPageSize: nextPageSize })); }} aria-label="Accounts per page" aria-controls="admin-account-directory-table"><option value={10}>10</option><option value={25}>25</option><option value={50}>50</option><option value={100}>100</option></select></label>
              {hasDirectoryFilters && <button className="admin-filter-reset" type="button" onClick={() => { setQuery(""); setDebouncedQuery(""); setRoleFilter("all"); setPage(0); }} disabled={refreshing}>Clear filters</button>}
            </div>
            <p className="admin-directory-status" id="admin-directory-status" role="status" aria-live="polite">{directoryFilterPending ? "Updating account results…" : refreshing ? "Updating account results…" : directoryError ? "Account results could not be retrieved. Use Refresh data to try again." : hasDirectoryFilters ? "Showing " + totalUsers.toLocaleString() + " matching accounts. Search and role filters are applied on the server." : "Showing all accounts. Search and role filters are applied on the server."}{directoryLoadedAt && !directoryError ? " Last successful retrieval: " + formatManilaDateTime(directoryLoadedAt) + " (Asia/Manila)." : ""}</p>
            <div className="admin-table-wrap" role="region" aria-label="Account results; horizontally scrollable" tabIndex={0} aria-busy={loading || refreshing || directoryFilterPending}>
              <table className="admin-table" id="admin-account-directory-table" aria-label="Administrator account directory" aria-describedby="admin-directory-status">
                <caption className="admin-table-caption">Application users, assigned roles, and role actions.</caption>
                <thead><tr><th scope="col">Account</th><th scope="col">Role</th><th scope="col">Created</th><th scope="col">Actions</th></tr></thead>
                <tbody>
                  {directoryFilterPending ? (
                    <tr><td colSpan={4}><div className="admin-empty" role="status" aria-live="polite"><LoaderCircle size={19} className="admin-spin" /> Applying search…</div></td></tr>
                  ) : loading && users.length === 0 ? (
                    <tr><td colSpan={4}><div className="admin-empty" role="status" aria-live="polite"><LoaderCircle size={19} className="admin-spin" /> Loading accounts from Supabase…</div></td></tr>
                  ) : filteredUsers.length === 0 ? (
                    <tr><td colSpan={4}><div className="admin-empty"><Users size={20} /><strong>{directoryError ? "User data is unavailable" : "No accounts match this filter"}</strong><span>{directoryError ? "Account records could not be loaded." : "Try another search or role filter."}</span>{directoryError && <button className="admin-filter-reset" type="button" onClick={() => { void refresh(); }} disabled={refreshing}>Retry account directory</button>}</div></td></tr>
                  ) : filteredUsers.map((user) => (
                    <Fragment key={user.id}>
                      <tr className={expandedAccountId === user.id ? "admin-account-row--expanded" : undefined}>
                        <td><div className="admin-account"><span className="admin-account__avatar">{initials(user.name)}</span><span><strong>{user.name}</strong><small>{user.email}</small><small className="admin-account__id">Profile #{user.id}</small><small className="admin-account__id">Access: {user.account_status === "deleted" ? "Deleted" : user.account_status === "suspended" ? "Suspended" : "Active"}</small></span></div></td>
                        <td><span className={"admin-role admin-role--" + user.role}>{displayRole(user.role)}</span></td>
                        <td className="admin-date">{formatDate(user.created_at)}</td>
                        <td>
                          <div className="admin-account-actions">
                            <button
                              className="admin-account-details"
                              type="button"
                              aria-label={(expandedAccountId === user.id ? "Hide details for " : "View details for ") + user.name}
                              aria-expanded={expandedAccountId === user.id}
                              aria-controls={"admin-account-details-" + user.id}
                              onClick={() => setExpandedAccountId((current) => current === user.id ? null : user.id)}
                            >
                              {expandedAccountId === user.id ? "Hide details" : "View details"}
                            </button>
                            {user.role === "admin" ? (
                              <span className="admin-provisioned">Operator managed</span>
                            ) : user.account_status === "deleted" ? (
                              <span className="admin-provisioned">Terminal account</span>
                            ) : (
                              <button
                                className="admin-change-role"
                                type="button"
                                aria-label={"Change role for " + user.name}
                                onClick={() => openRoleChange(user)}
                                disabled={loading || refreshing || directoryFilterPending || Boolean(directoryError)}
                              >
                                <ArrowDownUp size={14} /> Change role
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                      {expandedAccountId === user.id && (
                        <tr className="admin-account-details-row">
                          <td colSpan={4}>
                            <section
                              className="admin-account-details-panel"
                              id={"admin-account-details-" + user.id}
                              aria-label={"Details for " + user.name}
                            >
                              <div><span>Profile identifier</span><strong>#{user.id}</strong></div>
                              <div><span>Account role</span><strong>{displayRole(user.role)}</strong></div>
                              <div><span>Account created</span><strong>{formatDate(user.created_at)}</strong></div>
                              {user.role !== "admin" && <AdminAccountLifecycleControl
                                profileId={user.id}
                                accountName={user.name}
                                status={user.account_status}
                                onUpdated={(nextStatus) => {
                                  setUsers((current) => current.map((entry) =>
                                    entry.id === user.id ? { ...entry, account_status: nextStatus } : entry
                                  ));
                                  setDirectoryLoadedAt(new Date().toISOString());
                                  if (accountActivityAccountId === user.id) {
                                    void loadAccountActivity({ ...user, account_status: nextStatus });
                                  }
                                }}
                              />}
                              <div className="admin-account-activity">
                                <button
                                  className="admin-account-details"
                                  type="button"
                                  aria-expanded={accountActivityAccountId === user.id}
                                  aria-label={(accountActivityAccountId === user.id ? "Hide activity for " : "View activity for ") + user.name}
                                  onClick={() => toggleAccountActivity(user)}
                                >
                                  {accountActivityAccountId === user.id ? "Hide activity" : "View activity"}
                                </button>
                                {accountActivityAccountId === user.id && (
                                  <div className="admin-account-activity__results" aria-live="polite">
                                    <button className="admin-account-details" type="button" onClick={() => { void loadAccountActivity(user); }} disabled={accountActivityLoading || accountActivityLoadingMore}>
                                      {accountActivityLoading ? "Refreshing…" : "Refresh activity"}
                                    </button>
                                    {accountActivityLoading ? (
                                      <p role="status"><LoaderCircle size={15} className="admin-spin" /> Loading activity…</p>
                                    ) : accountActivityError ? (
                                      <p role="status">{accountActivityError}</p>
                                    ) : accountActivityEvents.length === 0 ? (
                                      <p>No events in connected sources.</p>
                                    ) : (
                                      <>
                                        <p>{accountActivityEvents.length.toLocaleString()} entries.</p>
                                        <ul>
                                          {accountActivityEvents.map((event) => (
                                            <li key={event.event_id}>
                                              <span>{event.source === "account_lifecycle_audit_logs" && event.event_type === "account_soft_deleted"
                                                ? "Account soft-deleted (records retained)"
                                                : event.summary}</span>
                                              <small>{event.source.replaceAll("_", " ")} · {formatManilaDateTime(event.occurred_at)}</small>
                                            </li>
                                          ))}
                                        </ul>
                                        {accountActivityHasMore && (
                                          <button className="admin-account-details" type="button" onClick={() => { void loadMoreAccountActivity(user.id); }} disabled={accountActivityLoadingMore}>
                                            {accountActivityLoadingMore ? "Loading older…" : "Load older"}
                                          </button>
                                        )}
                                      </>
                                    )}
                                  </div>
                                )}
                              </div>
                              <AdminAccountSessions key={user.id} profileId={user.id} accountName={user.name} onFindSessionActivity={(sessionId) => navigateToSection("audit", sessionId)} />
                            </section>
                          </td>
                        </tr>
                      )}
                    </Fragment>
                  ))}
                </tbody>
              </table>
            </div>
            <nav className="admin-pagination" aria-label="User directory pagination" aria-controls="admin-account-directory-table"><span role="status" aria-live="polite">{totalUsers === 0 ? "Showing 0 accounts" : `Showing ${page * pageSize + 1}–${Math.min((page + 1) * pageSize, totalUsers)} of ${totalUsers.toLocaleString()} accounts`} <span aria-hidden="true">·</span> Page {totalUsers === 0 ? 0 : page + 1} of {Math.max(1, Math.ceil(totalUsers / pageSize))}</span><div><button type="button" aria-label="Previous page of accounts" onClick={() => setPage((current) => Math.max(0, current - 1))} disabled={page === 0 || refreshing || directoryFilterPending || Boolean(directoryError)}>Previous</button><button type="button" aria-label="Next page of accounts" onClick={() => setPage((current) => current + 1)} disabled={refreshing || directoryFilterPending || Boolean(directoryError) || (page + 1) * pageSize >= totalUsers}>Next</button></div></nav>

          </section>

          {activeSection === "audit" && <AuditLogsPage profile={profile} />}
          {activeSection === "security" && (
            <AdminSecurityWorkspace
              profile={profile}
              onFindRelated={(reference) => navigateToSection("audit", reference)}
            />
          )}
          {activeSection === "settings" && (
            <AdminSettingsWorkspace
              settingsPage={settingsPage}
              preferences={preferences}
              preferencesDirty={preferencesDirty}
              preferencesError={preferencesError}
              onNavigate={navigateToSettingsPage}
              onDensityChange={(density) => setPreferences((current) => ({ ...current, density }))}
              onDirectoryPageSizeChange={(next) => {
                setPreferences((current) => ({ ...current, directoryPageSize: next }));
                setPageSize(next);
                setPage(0);
              }}
              onReducedMotionChange={(enabled) => setPreferences((current) => ({ ...current, reducedMotion: enabled }))}
              onHighContrastChange={(enabled) => setPreferences((current) => ({ ...current, highContrast: enabled }))}
              onContextualHelpChange={(enabled) => setPreferences((current) => ({ ...current, contextualHelp: enabled }))}
              onReset={resetPreferences}
              onSave={savePreferences}
            />
          )}
          {activeSection === "recovery" && (
            <nav className="admin-continuity-nav" aria-label="Data and continuity views">
              <button type="button" className={continuityPage === "recovery" ? "admin-continuity-nav__item is-active" : "admin-continuity-nav__item"} aria-current={continuityPage === "recovery" ? "page" : undefined} onClick={() => navigateToContinuityPage("recovery")}>Backup &amp; recovery</button>
              <button type="button" className={continuityPage === "attachments" ? "admin-continuity-nav__item is-active" : "admin-continuity-nav__item"} aria-current={continuityPage === "attachments" ? "page" : undefined} onClick={() => navigateToContinuityPage("attachments")}>Attachment safeguards</button>
            </nav>
          )}
          {activeSection === "recovery" && continuityPage === "recovery" && (
            <section className="admin-panel admin-recovery-panel" aria-labelledby="admin-recovery-title">
              <div className="admin-panel__heading">
                <div className="admin-panel__title-with-help"><div><p className="admin-eyebrow">BUSINESS CONTINUITY</p><h2 id="admin-recovery-title"><HardDrive size={19} /> Backup &amp; recovery</h2></div></div>
              </div>
              <AdminRecoveryEvidence />
            </section>
          )}
          {activeSection === "recovery" && continuityPage === "attachments" && (
            <section className="admin-panel admin-attachment-panel" aria-labelledby="admin-attachment-title">
              <div className="admin-panel__heading">
                <div className="admin-panel__title-with-help"><div><p className="admin-eyebrow">INCIDENT ATTACHMENTS</p><h2 id="admin-attachment-title"><Images size={19} /> Incident attachments</h2></div></div>
              </div>
              <AdminAttachmentInventory />
            </section>
          )}
          <footer className="admin-footer"><span>TACRESQ · ADMINISTRATION</span><span>Administrator permissions are checked before each action</span></footer>
        </div>
      </main>

      {showBackToTop && (
        <button
          className="admin-back-to-top"
          type="button"
          aria-label="Back to top"
          title="Back to top"
          onClick={() => window.scrollTo({ top: 0, behavior: preferences.reducedMotion ? "auto" : "smooth" })}
        >
          <ArrowUp size={18} aria-hidden="true" />
        </button>
      )}

      {target && (
        <div className="admin-modal-scrim" ref={modalRoot} role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget && !saving) { setTarget(null); setReason(""); } }}>
          {target ? (
            <section className="admin-modal" role="dialog" aria-modal="true" aria-labelledby="admin-role-dialog-title" aria-describedby="admin-role-dialog-description">
              <button className="admin-modal__close" type="button" aria-label="Close role change" onClick={() => setTarget(null)} disabled={saving}><X size={18} /></button>
              <div className="admin-modal__icon"><ShieldCheck size={22} /></div><p className="admin-eyebrow">PRIVILEGED ACTION</p><h2 id="admin-role-dialog-title">Change account role</h2>
              <p className="admin-modal__description" id="admin-role-dialog-description">You are changing access for <strong>{target.name}</strong> ({target.email}).</p>
              <div className="admin-role-transition"><div><span>Current role</span><strong>{displayRole(target.role)}</strong></div><span>→</span><div><span>New role</span><strong>{displayRole(nextRole)}</strong></div></div>
              <label className="admin-form-label" htmlFor="admin-new-role">New role</label><select id="admin-new-role" value={nextRole} onChange={(event) => setNextRole(event.target.value as AdminManagedRole)} disabled={saving}>{roleOptions.map((role) => <option key={role} value={role}>{displayRole(role)}</option>)}</select>
              <label className="admin-form-label" htmlFor="admin-change-reason">Reason <span>Required</span></label><textarea id="admin-change-reason" value={reason} onChange={(event) => setReason(event.target.value)} minLength={10} maxLength={500} rows={4} disabled={saving} aria-describedby="admin-reason-count" />
              <div className="admin-reason-count" id="admin-reason-count">{reason.trim().length}/500 · minimum 10</div>
              <div className="admin-modal__actions"><button className="admin-modal-cancel" type="button" onClick={() => setTarget(null)} disabled={saving}>Cancel</button><button className="admin-modal-confirm" type="button" onClick={() => { void confirmRoleChange(); }} disabled={saving || nextRole === target.role || reason.trim().length < 10 || reason.trim().length > 500}>Confirm role change</button></div>
            </section>
          ) : null}
        </div>
      )}
    </div>
  );
}
