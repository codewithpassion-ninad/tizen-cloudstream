import { h } from "preact";
import { useState } from "preact/hooks";
import { HealthResponse, ProfileDto } from "../api/types";
import { Icon, IconName } from "./Icons";

export type AppViewName =
  | "home"
  | "movies"
  | "series"
  | "anime"
  | "library"
  | "watchlist"
  | "search"
  | "live"
  | "settings"
  | "details";

interface SidebarProps {
  activeView: AppViewName;
  prevView: AppViewName;
  statusText: string;
  statusOk: boolean | null;
  activeProfile: ProfileDto | null;
  health: HealthResponse | null;
  onNavigate: (view: AppViewName) => void;
}

export function hasEnabledLiveProvider(health: HealthResponse | null): boolean {
  if (!health || !health.providers) return false;
  return health.providers.some(
    (p) =>
      p.enabled &&
      (String(p.kind || "").toUpperCase() === "LIVE" ||
        (Array.isArray(p.capabilities) && p.capabilities.indexOf("LIVE") !== -1))
  );
}

export function Sidebar(props: SidebarProps) {
  const { activeView, prevView, statusText, statusOk, activeProfile, health, onNavigate } = props;
  const [expanded, setExpanded] = useState(false);

  const currentHighlight = activeView === "details" ? prevView : activeView;

  const pillClass =
    statusOk === true
      ? "status-pill ok"
      : statusOk === false
      ? "status-pill err"
      : "status-pill";

  const showLive = hasEnabledLiveProvider(health);

  const navItems: Array<{ id: AppViewName; icon: IconName; label: string }> = [
    { id: "home", icon: "home", label: "Home" },
    { id: "movies", icon: "movies", label: "Movies" },
    { id: "series", icon: "series", label: "Series" },
    { id: "anime", icon: "anime", label: "Anime" },
    { id: "library", icon: "library", label: "Library" },
    { id: "watchlist", icon: "watchlist", label: "My List" },
    { id: "search", icon: "search", label: "Search" }
  ];

  if (showLive) {
    navItems.push({ id: "live", icon: "live", label: "Live" });
  }

  navItems.push({ id: "settings", icon: "settings", label: "Settings" });

  return (
    <aside
      id="sidebar"
      class={expanded ? "sidebar-expanded" : "sidebar-compact"}
      onFocusIn={() => setExpanded(true)}
      onFocusOut={(e) => {
        const nextTarget = e.relatedTarget as Node | null;
        if (!nextTarget || !(e.currentTarget as HTMLElement).contains(nextTarget)) {
          setExpanded(false);
        }
      }}
      onMouseEnter={() => setExpanded(true)}
      onMouseLeave={() => setExpanded(false)}
    >
      <div class="brand">
        <span class="brand-dot" />
        <span class="brand-label">CloudStream</span>
      </div>

      {activeProfile ? (
        <div class="profile-badge" title={activeProfile.name}>
          <span class="profile-avatar">{activeProfile.name.slice(0, 1).toUpperCase()}</span>
          <span class="profile-name">{activeProfile.name}</span>
        </div>
      ) : null}

      <nav id="nav-list" aria-label="Main navigation">
        {navItems.map((item) => {
          const isSelected = currentHighlight === item.id;
          return (
            <button
              key={item.id}
              type="button"
              class={"nav-btn focusable" + (isSelected ? " active-nav selected" : "")}
              data-nav={item.id}
              aria-current={isSelected ? "page" : undefined}
              onClick={() => onNavigate(item.id)}
            >
              <span class="nav-icon" aria-hidden="true">
                <Icon name={item.icon} size={20} />
              </span>
              <span class="nav-label">{item.label}</span>
            </button>
          );
        })}
      </nav>

      <div id="server-status" class={pillClass} title={statusText}>
        <span class="status-dot" />
        <span class="status-label">{statusText}</span>
      </div>
    </aside>
  );
}
