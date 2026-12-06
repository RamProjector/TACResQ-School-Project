import { useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { Bell, RefreshCw, X } from "lucide-react";
import type { AdminInboxNotification } from "@/lib/supabase";

type NotificationFilter = "all" | "unread";

type AdminNotificationCenterProps = {
  notifications: AdminInboxNotification[];
  unreadCount: number;
  open: boolean;
  loading: boolean;
  error: string | null;
  actionId: number | null;
  onOpenChange: (open: boolean) => void;
  onRefresh: () => void;
  onMarkRead: (id: number) => void;
};

function formatNotificationDate(value: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Time unavailable";
  return new Intl.DateTimeFormat("en-PH", {
    timeZone: "Asia/Manila",
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
}

/** Controlled notification inbox; data loading and mutations remain in AdminConsole. */
export default function AdminNotificationCenter({
  notifications,
  unreadCount,
  open,
  loading,
  error,
  actionId,
  onOpenChange,
  onRefresh,
  onMarkRead,
}: AdminNotificationCenterProps) {
  const [filter, setFilter] = useState<NotificationFilter>("all");
  const anchorRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const panelRef = useRef<HTMLElement>(null);
  const [panelPosition, setPanelPosition] = useState({ top: 76, right: 16 });
  const visibleNotifications = useMemo(
    () => filter === "unread" ? notifications.filter((item) => item.read_at === null) : notifications,
    [filter, notifications],
  );

  useEffect(() => {
    if (!open) return;
    const updatePosition = () => {
      const trigger = triggerRef.current;
      if (!trigger) return;
      const rect = trigger.getBoundingClientRect();
      const panelHeight = Math.min(440, window.innerHeight - 24);
      setPanelPosition({
        top: Math.max(12, Math.min(rect.bottom + 8, window.innerHeight - panelHeight - 12)),
        right: Math.max(12, window.innerWidth - rect.right),
      });
    };
    updatePosition();
    closeRef.current?.focus();
    const closePanel = (event: MouseEvent | KeyboardEvent) => {
      if (event instanceof KeyboardEvent && event.key === "Escape") {
        onOpenChange(false);
        triggerRef.current?.focus();
        return;
      }
      if (event instanceof MouseEvent && event.target instanceof Node
        && !anchorRef.current?.contains(event.target)
        && !panelRef.current?.contains(event.target)) {
        onOpenChange(false);
      }
    };
    document.addEventListener("mousedown", closePanel);
    document.addEventListener("keydown", closePanel);
    window.addEventListener("resize", updatePosition);
    window.addEventListener("scroll", updatePosition, true);
    return () => {
      document.removeEventListener("mousedown", closePanel);
      document.removeEventListener("keydown", closePanel);
      window.removeEventListener("resize", updatePosition);
      window.removeEventListener("scroll", updatePosition, true);
    };
  }, [open, onOpenChange]);

  return (
    <div className="admin-notification-anchor" ref={anchorRef}>
      <button
        ref={triggerRef}
        className="admin-notification-trigger"
        type="button"
        aria-label={unreadCount > 0 ? `Notifications, ${unreadCount} unread` : "Notifications"}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls="admin-notification-panel"
        onClick={() => onOpenChange(!open)}
      >
        <Bell size={19} aria-hidden="true" />
        {unreadCount > 0 && <span className="admin-notification-count" aria-hidden="true">{unreadCount > 99 ? "99+" : unreadCount}</span>}
      </button>
      {open && typeof document !== "undefined" && createPortal(
        <section ref={panelRef} className="admin-notification-panel" id="admin-notification-panel" role="dialog" aria-label="Notifications" aria-modal="false" style={{ top: panelPosition.top, right: panelPosition.right }}>
          <div className="admin-notification-panel__header">
            <div><h2>Notifications</h2><span>{unreadCount ? `${unreadCount} unread` : "No unread items"}</span></div>
            <div className="admin-notification-panel__actions">
              <button type="button" aria-label="Refresh notifications" title="Refresh notifications" onClick={onRefresh} disabled={loading}>
                <RefreshCw size={15} className={loading ? "admin-notification-refresh--loading" : undefined} />
              </button>
              <button ref={closeRef} type="button" aria-label="Close notifications" onClick={() => {
                onOpenChange(false);
                triggerRef.current?.focus();
              }}><X size={17} /></button>
            </div>
          </div>
          <div className="admin-notification-filters" role="group" aria-label="Filter notifications">
            <button type="button" aria-pressed={filter === "all"} className={filter === "all" ? "is-active" : undefined} onClick={() => setFilter("all")}>
              All <span>{notifications.length}</span>
            </button>
            <button type="button" aria-pressed={filter === "unread"} className={filter === "unread" ? "is-active" : undefined} onClick={() => setFilter("unread")}>
              Unread <span>{unreadCount}</span>
            </button>
          </div>
          {loading && notifications.length === 0 ? (
            <div className="admin-notification-state" role="status">Loading notifications…</div>
          ) : error ? (
            <div className="admin-notification-state admin-notification-state--error" role="alert">
              <span>{error}</span>
              <button type="button" onClick={onRefresh}>Try again</button>
            </div>
          ) : visibleNotifications.length === 0 ? (
            <div className="admin-notification-state" role="status">{filter === "unread" ? "No unread notifications." : "No notifications recorded."}</div>
          ) : (
            <ul className="admin-notification-list" aria-live="polite">
              {visibleNotifications.map((item) => (
                <li key={item.id} className={item.read_at === null ? "is-unread" : undefined}>
                  <div className="admin-notification-item__copy">
                    <strong>{item.title}</strong>
                    <p>{item.body}</p>
                    <time dateTime={item.created_at}>{formatNotificationDate(item.created_at)}</time>
                  </div>
                  {item.read_at === null && (
                    <button
                      type="button"
                      className="admin-notification-mark-read"
                      aria-label={`Mark ${item.title} as read`}
                      disabled={actionId === item.id}
                      onClick={() => onMarkRead(item.id)}
                    >{actionId === item.id ? "…" : "Mark read"}</button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </section>,
        document.body,
      )}
    </div>
  );
}
