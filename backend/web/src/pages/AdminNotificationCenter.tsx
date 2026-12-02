import { useEffect, useMemo, useRef, useState } from "react";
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
  const visibleNotifications = useMemo(
    () => filter === "unread" ? notifications.filter((item) => item.read_at === null) : notifications,
    [filter, notifications],
  );

  useEffect(() => {
    if (!open) return;
    closeRef.current?.focus();
    const closePanel = (event: MouseEvent | KeyboardEvent) => {
      if (event instanceof KeyboardEvent && event.key === "Escape") {
        onOpenChange(false);
        triggerRef.current?.focus();
        return;
      }
      if (event instanceof MouseEvent && event.target instanceof Node
        && !anchorRef.current?.contains(event.target)) {
        onOpenChange(false);
      }
    };
    document.addEventListener("mousedown", closePanel);
    document.addEventListener("keydown", closePanel);
    return () => {
      document.removeEventListener("mousedown", closePanel);
      document.removeEventListener("keydown", closePanel);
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
      {open && (
        <section className="admin-notification-panel" id="admin-notification-panel" role="dialog" aria-label="Notifications" aria-modal="false">
          <div className="admin-notification-panel__header">
            <div><h2>Notifications</h2><span>{unreadCount ? `${unreadCount} unread` : "All caught up"}</span></div>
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
            <div className="admin-notification-state">{filter === "unread" ? "No unread notifications." : "No notifications yet."}</div>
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
        </section>
      )}
    </div>
  );
}
