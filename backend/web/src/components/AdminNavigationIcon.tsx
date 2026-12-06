export type AdminNavigationIconName =
  | "overview"
  | "analytics"
  | "users"
  | "audit"
  | "security"
  | "settings";

type AdminNavigationIconProps = {
  name: AdminNavigationIconName;
  size?: number;
};

export function AdminNavigationIcon({ name, size = 18 }: AdminNavigationIconProps) {
  const common = {
    fill: "none",
    stroke: "currentColor",
    strokeWidth: 1.7,
    strokeLinecap: "round" as const,
    strokeLinejoin: "round" as const,
  };

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      aria-hidden="true"
      focusable="false"
      {...common}
    >
      {name === "overview" && (
        <>
          <rect x="3.5" y="3.5" width="7" height="7" rx="1.5" />
          <rect x="13.5" y="3.5" width="7" height="7" rx="1.5" />
          <rect x="3.5" y="13.5" width="7" height="7" rx="1.5" />
          <path d="M15 13.5h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1-1.5 1.5h-4a1.5 1.5 0 0 1-1.5-1.5v-4a1.5 1.5 0 0 1 1.5-1.5Z" />
        </>
      )}
      {name === "analytics" && (
        <>
          <path d="M4 4.5v15h16" />
          <rect x="7" y="12" width="2.5" height="5.5" rx=".6" />
          <rect x="11.2" y="8.5" width="2.5" height="9" rx=".6" />
          <rect x="15.4" y="5.5" width="2.5" height="12" rx=".6" />
        </>
      )}
      {name === "users" && (
        <>
          <circle cx="9" cy="8" r="3.1" />
          <path d="M3.5 20v-1.2a5.5 5.5 0 0 1 11 0V20" />
          <path d="M16 5.2a3.1 3.1 0 0 1 0 5.9M17.1 14.2a4.7 4.7 0 0 1 3.4 4.5V20" />
        </>
      )}
      {name === "audit" && (
        <>
          <path d="M6 3.5h8l4 4V20a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4.5a1 1 0 0 1 1-1Z" />
          <path d="M14 3.8V8h4M8.5 12h7M8.5 15.5h7M8.5 18.5h4" />
        </>
      )}
      {name === "security" && (
        <>
          <path d="M12 3 19 6v5.2c0 4.4-2.8 7.8-7 9.8-4.2-2-7-5.4-7-9.8V6l7-3Z" />
          <path d="m8.7 11.9 2.2 2.2 4.5-4.7" />
        </>
      )}
      {name === "settings" && (
        <>
          <path d="M4 6.5h5M13 6.5h7M4 12h9M17 12h3M4 17.5h2M10 17.5h10" />
          <circle cx="11" cy="6.5" r="2" />
          <circle cx="15" cy="12" r="2" />
          <circle cx="8" cy="17.5" r="2" />
        </>
      )}
    </svg>
  );
}
