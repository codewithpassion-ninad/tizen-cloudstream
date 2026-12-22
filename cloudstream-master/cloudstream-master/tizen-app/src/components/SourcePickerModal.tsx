import { h } from "preact";
import { useEffect, useState } from "preact/hooks";
import { ApiClient } from "../api/client";
import { TitleDetailsResponse, V4TitleSourceDto } from "../api/types";
import { Icon } from "./Icons";

interface SourcePickerModalProps {
  apiClient: ApiClient;
  details: TitleDetailsResponse;
  onSelectSource: (source: V4TitleSourceDto) => void;
  onClose: () => void;
}

function getSourceSpecPills(s: V4TitleSourceDto): string[] {
  const pills: string[] = [];
  if (s.qualityLabel) pills.push(s.qualityLabel);
  else if (s.height) pills.push(s.height + "p");
  if (s.container) pills.push(s.container.toUpperCase());
  if (s.videoCodec) pills.push(s.videoCodec.toUpperCase());
  if (s.audioCodec) pills.push(s.audioCodec.toUpperCase());
  if (s.bitrateBps && s.bitrateBps > 0) {
    pills.push((s.bitrateBps / 1000000).toFixed(1) + " Mbps");
  }
  return pills;
}

export function formatIncompatibilityReason(s: V4TitleSourceDto): string {
  if (s.compatible !== false) return "";

  const hints: string[] = [];
  const rawReason = s.reason ? s.reason.trim() : "";
  const lowerReason = rawReason.toLowerCase();
  const vCodec = (s.videoCodec || "").toLowerCase();
  const aCodec = (s.audioCodec || "").toLowerCase();

  if ((s.height && s.height > 1080) || lowerReason.indexOf("2160") !== -1 || lowerReason.indexOf("4k") !== -1 || lowerReason.indexOf("1080p") !== -1) {
    hints.push("Exceeds this TV's 1080p Full HD limit");
  }
  if (vCodec === "av01" || vCodec === "av1" || lowerReason.indexOf("av1") !== -1) {
    hints.push("AV1 video cannot be decoded on 2020 Samsung TVs");
  }
  if (aCodec === "dts" || aCodec === "truehd" || lowerReason.indexOf("dts") !== -1 || lowerReason.indexOf("truehd") !== -1) {
    hints.push("DTS/TrueHD audio is unsupported by TV speakers");
  }
  if (s.bitrateBps && s.bitrateBps > 20000000) {
    hints.push("Bitrate exceeds the 20 Mbps Wi-Fi/hardware cap");
  }

  if (rawReason) {
    if (hints.length > 0 && rawReason.length < 48) {
      return rawReason + " (" + hints.join("; ") + ")";
    }
    return rawReason;
  }

  if (hints.length > 0) {
    return hints.join(". ") + ".";
  }
  return "This stream format is not supported on Samsung 2020 1080p TVs (requires H.264/HEVC up to 1080p with AAC/AC3/EAC3 audio).";
}

function sortSourcesByCompatibility(list: V4TitleSourceDto[]): V4TitleSourceDto[] {
  const compatible: V4TitleSourceDto[] = [];
  const incompatible: V4TitleSourceDto[] = [];
  for (let i = 0; i < list.length; i++) {
    if (list[i].compatible === false) {
      incompatible.push(list[i]);
    } else {
      compatible.push(list[i]);
    }
  }
  return compatible.concat(incompatible);
}

export function SourcePickerModal(props: SourcePickerModalProps) {
  const { apiClient, details, onSelectSource, onClose } = props;
  const [sources, setSources] = useState<V4TitleSourceDto[]>(() =>
    sortSourcesByCompatibility(details.sources || [])
  );
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    apiClient
      .getTitleSourcesV4(details.canonicalId)
      .then((fetched) => {
        if (!active) return;
        const merged: V4TitleSourceDto[] = [];
        const seen: Record<string, boolean> = {};
        const combined = (fetched || []).concat(details.sources || []);
        for (let i = 0; i < combined.length; i++) {
          const s = combined[i];
          const key = s.providerId + ":" + s.providerItemId + ":" + s.label;
          if (!seen[key]) {
            seen[key] = true;
            merged.push(s);
          }
        }
        setSources(sortSourcesByCompatibility(merged));
        setLoading(false);
      })
      .catch((err) => {
        if (!active) return;
        setSources(sortSourcesByCompatibility(details.sources || []));
        setError(err instanceof Error ? err.message : String(err));
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [apiClient, details.canonicalId, details.sources]);

  const compatibleCount = sources.filter((s) => s.compatible !== false).length;

  return (
    <div id="source-picker-modal" class="modal" role="dialog" aria-modal="true" aria-label="Choose Source">
      <div class="modal-box source-picker-box">
        <div class="header-row source-picker-header">
          <div>
            <div class="browse-eyebrow">STREAM SELECTION</div>
            <h2>Choose Source — {details.title}</h2>
          </div>
          <button
            id="btn-close-source-picker"
            type="button"
            class="focusable secondary-btn btn-with-icon"
            onClick={onClose}
          >
            <Icon name="close" size={16} />
            <span>Close</span>
          </button>
        </div>

        <p class="muted source-picker-subtitle">
          Verified for Samsung 20TV_BASIC2 (1080p @ 60fps, H.264/HEVC Level 4.1, AAC/AC3/EAC3).
          {!loading && sources.length > 0
            ? " " + compatibleCount + " of " + sources.length + " compatible."
            : ""}
        </p>

        {loading ? <p class="muted">Checking available sources...</p> : null}
        {error && sources.length === 0 ? <p class="muted">Failed to load sources: {error}</p> : null}

        {!loading && sources.length === 0 ? (
          <p class="muted">No in-app sources are available for this title.</p>
        ) : null}

        <div class="link-list source-card-list">
          {sources.map((s) => {
            const incompatible = s.compatible === false;
            const specPills = getSourceSpecPills(s);
            const reasonText = incompatible ? formatIncompatibilityReason(s) : "";
            return (
              <button
                key={s.providerId + ":" + s.providerItemId + ":" + s.label}
                type="button"
                class={"focusable source-option-btn source-card" + (incompatible ? " is-unavailable" : "")}
                disabled={incompatible}
                onClick={() => onSelectSource(s)}
              >
                <div class="source-option-main">
                  <div class="source-card-top">
                    <span class="card-source-badge source-provider-pill">{s.providerName}</span>
                    <span class="source-option-label">{s.label}</span>
                  </div>
                  {specPills.length > 0 ? (
                    <div class="source-spec-row">
                      {specPills.map((pill) => (
                        <span key={pill} class="source-spec-pill">
                          {pill}
                        </span>
                      ))}
                    </div>
                  ) : null}
                  {incompatible && reasonText ? (
                    <div class="source-incompat-reason">
                      <Icon name="alert" size={15} />
                      <span>{reasonText}</span>
                    </div>
                  ) : null}
                </div>
                <span class={"source-status-pill " + (incompatible ? "badge-warn" : "badge-ok")}>
                  {incompatible ? "Incompatible" : "Ready to Play"}
                </span>
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}
