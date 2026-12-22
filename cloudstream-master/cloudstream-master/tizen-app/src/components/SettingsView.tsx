import { h } from "preact";
import { useEffect, useState } from "preact/hooks";
import {
  HealthResponse,
  ProfileDto,
  ProfilePreferences,
  SubtitleBackgroundMode,
  SubtitleFontSize
} from "../api/types";
import { Icon, IconName } from "./Icons";

export type SettingsTabId = "server" | "playback" | "profiles" | "providers" | "about";

interface SettingsViewProps {
  serverUrl: string;
  health: HealthResponse | null;
  activeProfile: ProfileDto | null;
  profiles?: ProfileDto[];
  preferences: ProfilePreferences;
  testMessage: string;
  onSaveServerUrl: (url: string) => void;
  onSavePreferences: (prefs: ProfilePreferences) => void;
  onSwitchProfile?: (profile: ProfileDto) => void;
}

const REGION_OPTIONS = ["IN", "US", "GB", "CA", "AU", "DE", "JP"];
const AUDIO_LANG_OPTIONS = [
  { label: "English (en)", value: "en" },
  { label: "Hindi (hi)", value: "hi" },
  { label: "Japanese (ja)", value: "ja" },
  { label: "Spanish (es)", value: "es" },
  { label: "French (fr)", value: "fr" },
  { label: "Korean (ko)", value: "ko" }
];
const SUB_LANG_OPTIONS = [
  { label: "English (en)", value: "en" },
  { label: "Off", value: "off" },
  { label: "Hindi (hi)", value: "hi" },
  { label: "Spanish (es)", value: "es" },
  { label: "French (fr)", value: "fr" },
  { label: "Japanese (ja)", value: "ja" }
];
const FONT_SIZE_OPTIONS: Array<{ label: string; value: SubtitleFontSize }> = [
  { label: "Small", value: "small" },
  { label: "Medium", value: "medium" },
  { label: "Large", value: "large" }
];
const SUB_COLOR_OPTIONS = [
  { label: "White", value: "#FFFFFF" },
  { label: "Yellow", value: "#FDE047" },
  { label: "Ice Blue", value: "#93C5FD" }
];
const SUB_BG_OPTIONS: Array<{ label: string; value: SubtitleBackgroundMode }> = [
  { label: "None", value: "none" },
  { label: "Translucent", value: "translucent" },
  { label: "Solid", value: "solid" }
];

export function SettingsView(props: SettingsViewProps) {
  const {
    serverUrl,
    health,
    activeProfile,
    profiles,
    preferences,
    testMessage,
    onSaveServerUrl,
    onSavePreferences,
    onSwitchProfile
  } = props;

  const hasProfiles = Boolean(profiles && profiles.length > 0 && onSwitchProfile);
  const [activeTab, setActiveTab] = useState<SettingsTabId>("server");
  const [inputUrl, setInputUrl] = useState(serverUrl);
  const [draftPrefs, setDraftPrefs] = useState<ProfilePreferences>(preferences);

  useEffect(() => {
    setInputUrl(serverUrl);
  }, [serverUrl]);

  useEffect(() => {
    setDraftPrefs(preferences);
  }, [preferences]);

  useEffect(() => {
    if (activeTab === "profiles" && !hasProfiles) {
      setActiveTab("server");
    }
  }, [activeTab, hasProfiles]);

  function updateSub(patch: Partial<ProfilePreferences["subtitle"]>) {
    setDraftPrefs((prev) => ({
      ...prev,
      subtitle: {
        ...prev.subtitle,
        ...patch
      }
    }));
  }

  const navTabs: Array<{ id: SettingsTabId; label: string; icon: IconName }> = [
    { id: "server", label: "Connection", icon: "server" },
    { id: "playback", label: "Playback & Subtitles", icon: "sliders" }
  ];
  if (hasProfiles) {
    navTabs.push({ id: "profiles", label: "Profiles", icon: "user" });
  }
  navTabs.push({ id: "providers", label: "Providers & Health", icon: "shield" });
  navTabs.push({ id: "about", label: "About & Attribution", icon: "info" });

  const resolvedTab: SettingsTabId =
    activeTab === "profiles" && !hasProfiles ? "server" : activeTab;

  return (
    <section id="view-settings" class="view active">
      <header class="view-header">
        <div class="browse-eyebrow">SYSTEM PREFERENCES</div>
        <h1>Settings &amp; Companion Server</h1>
        <p class="muted view-subtitle">
          Manage your Companion Server connection, playback defaults, provider health, and TV profile.
        </p>
      </header>

      <div class="settings-shell">
        <nav class="settings-subnav" aria-label="Settings sections">
          {navTabs.map((tab) => {
            const isSelected = resolvedTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                data-settings-tab={tab.id}
                class={"focusable settings-nav-btn" + (isSelected ? " selected" : "")}
                aria-selected={isSelected ? "true" : "false"}
                onClick={() => setActiveTab(tab.id)}
              >
                <span class="settings-nav-icon" aria-hidden="true">
                  <Icon name={tab.icon} size={18} />
                </span>
                <span>{tab.label}</span>
              </button>
            );
          })}
        </nav>

        <div class="settings-content scroll-area">
          <div
            id="settings-panel-server"
            data-settings-panel="server"
            class={"settings-panel settings-card" + (resolvedTab === "server" ? "" : " hidden")}
          >
            <div class="section-title">Companion Server Connection</div>
            <p class="muted">
              Enter the LAN URL of your CloudStream Companion Server (e.g.{" "}
              <code>http://192.168.1.50:8095</code>).
            </p>
            <div class="search-bar">
              <input
                id="server-url-input"
                class="focusable tv-input"
                type="text"
                placeholder="http://192.168.1.x:8095"
                value={inputUrl}
                onInput={(e) => setInputUrl((e.target as HTMLInputElement).value)}
              />
              <button
                id="server-save-btn"
                type="button"
                class="focusable primary-btn"
                onClick={() => onSaveServerUrl(inputUrl)}
              >
                Save &amp; Test
              </button>
            </div>
            {testMessage ? (
              <div id="server-test-result" class="muted settings-status-msg">
                {testMessage}
              </div>
            ) : null}
          </div>

          <div
            id="settings-panel-playback"
            data-settings-panel="playback"
            class={"settings-panel settings-card" + (resolvedTab === "playback" ? "" : " hidden")}
          >
            <div class="header-row settings-panel-header">
              <div>
                <div class="section-title">Playback &amp; Subtitle Preferences</div>
                <p class="muted settings-panel-sub">
                  Profile:{" "}
                  <strong>{activeProfile ? activeProfile.name + " (" + activeProfile.id + ")" : "default"}</strong>{" "}
                  • Device Target: <strong>20TV_BASIC2 (1080p @ 60fps, 20 Mbps max)</strong>
                </p>
              </div>
              <button
                id="btn-save-preferences"
                type="button"
                class="focusable primary-btn btn-with-icon"
                onClick={() => onSavePreferences(draftPrefs)}
              >
                <Icon name="check" size={18} />
                <span>Save Preferences</span>
              </button>
            </div>

            <div class="settings-group">
              <div class="settings-label">Region</div>
              <div class="chip-row">
                {REGION_OPTIONS.map((reg) => (
                  <button
                    key={reg}
                    type="button"
                    class={"focusable chip-btn" + (draftPrefs.region === reg ? " selected" : "")}
                    onClick={() => setDraftPrefs((prev) => ({ ...prev, region: reg }))}
                  >
                    {reg}
                  </button>
                ))}
              </div>
            </div>

            <div class="settings-group">
              <div class="settings-label">Preferred Audio Language</div>
              <div class="chip-row">
                {AUDIO_LANG_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    class={"focusable chip-btn" + (draftPrefs.preferredLang === opt.value ? " selected" : "")}
                    onClick={() => setDraftPrefs((prev) => ({ ...prev, preferredLang: opt.value }))}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div class="settings-group">
              <div class="settings-label">Preferred Subtitle Language</div>
              <div class="chip-row">
                {SUB_LANG_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    class={"focusable chip-btn" + (draftPrefs.subtitleLang === opt.value ? " selected" : "")}
                    onClick={() => setDraftPrefs((prev) => ({ ...prev, subtitleLang: opt.value }))}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div class="settings-group">
              <div class="settings-label">Subtitle Font Size</div>
              <div class="chip-row">
                {FONT_SIZE_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    class={"focusable chip-btn" + (draftPrefs.subtitle.fontSize === opt.value ? " selected" : "")}
                    onClick={() => updateSub({ fontSize: opt.value })}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div class="settings-group">
              <div class="settings-label">Subtitle Color</div>
              <div class="chip-row">
                {SUB_COLOR_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    class={"focusable chip-btn" + (draftPrefs.subtitle.color === opt.value ? " selected" : "")}
                    onClick={() => updateSub({ color: opt.value })}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div class="settings-group">
              <div class="settings-label">Subtitle Background</div>
              <div class="chip-row">
                {SUB_BG_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    class={"focusable chip-btn" + (draftPrefs.subtitle.background === opt.value ? " selected" : "")}
                    onClick={() => updateSub({ background: opt.value })}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div class="settings-group">
              <div class="settings-label">
                Default Subtitle Delay:{" "}
                <strong>
                  {draftPrefs.subtitle.defaultDelayMs >= 0 ? "+" : ""}
                  {draftPrefs.subtitle.defaultDelayMs}ms
                </strong>
              </div>
              <div class="chip-row">
                <button
                  type="button"
                  class="focusable chip-btn"
                  onClick={() =>
                    updateSub({ defaultDelayMs: Math.max(-5000, draftPrefs.subtitle.defaultDelayMs - 250) })
                  }
                >
                  -250ms
                </button>
                <button
                  type="button"
                  class="focusable chip-btn"
                  onClick={() => updateSub({ defaultDelayMs: 0 })}
                >
                  Reset (0ms)
                </button>
                <button
                  type="button"
                  class="focusable chip-btn"
                  onClick={() =>
                    updateSub({ defaultDelayMs: Math.min(5000, draftPrefs.subtitle.defaultDelayMs + 250) })
                  }
                >
                  +250ms
                </button>
              </div>
            </div>

            <div class="settings-group">
              <div class="settings-label">Autoplay Next Episode</div>
              <div class="chip-row">
                <button
                  type="button"
                  class={"focusable chip-btn" + (draftPrefs.autoplayNext ? " selected" : "")}
                  onClick={() => setDraftPrefs((prev) => ({ ...prev, autoplayNext: true }))}
                >
                  On
                </button>
                <button
                  type="button"
                  class={"focusable chip-btn" + (!draftPrefs.autoplayNext ? " selected" : "")}
                  onClick={() => setDraftPrefs((prev) => ({ ...prev, autoplayNext: false }))}
                >
                  Off
                </button>
              </div>
            </div>
          </div>

          {hasProfiles ? (
            <div
              id="settings-panel-profiles"
              data-settings-panel="profiles"
              class={"settings-panel settings-card" + (resolvedTab === "profiles" ? "" : " hidden")}
            >
              <div class="section-title">User Profiles</div>
              <p class="muted">
                Switch between household profiles for isolated Continue Watching, Watchlist, and Kids rating filters.
              </p>
              <div class="chip-row">
                {profiles!.map((prof) => (
                  <button
                    key={prof.id}
                    type="button"
                    class={
                      "focusable chip-btn" +
                      (activeProfile && activeProfile.id === prof.id ? " selected" : "")
                    }
                    onClick={() => onSwitchProfile!(prof)}
                  >
                    {prof.name}{prof.isKids ? " (Kids)" : ""}
                  </button>
                ))}
              </div>
            </div>
          ) : null}

          <div
            id="settings-panel-providers"
            data-settings-panel="providers"
            class={"settings-panel settings-card" + (resolvedTab === "providers" ? "" : " hidden")}
          >
            <div class="section-title">Connected Providers &amp; Health</div>
            {health ? (
              <div class="provider-health-list">
                <div class="muted">
                  Server v{health.version} • DB Schema v{health.dbMigrationVersion} • Providers:{" "}
                  {health.providers.length}
                </div>
                {health.providers.map((p) => {
                  const statusLabel = p.enabled ? p.healthStatus : "DISABLED";
                  const isHealthy = p.enabled && p.healthStatus === "HEALTHY";
                  const isDanger =
                    p.enabled &&
                    (p.healthStatus === "CIRCUIT_OPEN" ||
                      p.healthStatus === "CONFIG_ERROR" ||
                      p.healthStatus === "NEEDS_AUTH");
                  const badgeClass = isHealthy ? "badge-ok" : isDanger ? "badge-danger" : "badge-warn";
                  return (
                    <div key={p.id} class="provider-health-row">
                      <div>
                        <strong>{p.name}</strong>{" "}
                        <span class="muted">
                          ({p.kind}
                          {p.capabilities && p.capabilities.length > 0
                            ? " • " + p.capabilities.join(", ")
                            : ""}
                          )
                        </span>
                        {p.lastError ? (
                          <div class="provider-last-error">{p.lastError}</div>
                        ) : null}
                      </div>
                      <div class="provider-health-right">
                        {p.failureCount > 0 ? (
                          <span class="muted provider-failure-count">
                            Failures: {p.failureCount}
                          </span>
                        ) : null}
                        <span class={badgeClass}>{statusLabel}</span>
                      </div>
                    </div>
                  );
                })}
              </div>
            ) : (
              <p class="muted">Server disconnected. Save &amp; Test a Companion Server URL in Connection.</p>
            )}
          </div>

          <div
            id="settings-panel-about"
            data-settings-panel="about"
            class={"settings-panel settings-card" + (resolvedTab === "about" ? "" : " hidden")}
          >
            <div class="section-title">Device Profile &amp; Attribution</div>
            <div class="about-spec-grid">
              <div class="about-spec-row">
                <span class="muted">TV Model Profile</span>
                <strong>Samsung 2020 4-Series (20TV_BASIC2)</strong>
              </div>
              <div class="about-spec-row">
                <span class="muted">Runtime Platform</span>
                <strong>Tizen 5.5 • Chromium M69</strong>
              </div>
              <div class="about-spec-row">
                <span class="muted">Playback Envelope</span>
                <strong>1920×1080 @ 60fps • ≤ 20 Mbps • H.264 / HEVC L4.1</strong>
              </div>
              <div class="about-spec-row">
                <span class="muted">Audio Support</span>
                <strong>AAC • AC3 • EAC3 (DTS / TrueHD / AV1 filtered)</strong>
              </div>
            </div>
            <div class="section-title about-attribution-title">Attribution</div>
            <p class="muted about-attribution-copy">
              Metadata enrichment, synopsis, cast, and artwork provided by TMDB. This product uses the
              TMDB API but is not endorsed or certified by TMDB.
            </p>
          </div>
        </div>
      </div>
    </section>
  );
}
