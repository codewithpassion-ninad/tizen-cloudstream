import { h } from "preact";
import { useEffect, useState } from "preact/hooks";
import { ApiClient } from "../api/client";
import { MediaCardDto } from "../api/types";
import { Icon, IconName } from "./Icons";

interface MediaCardProps {
  item: MediaCardDto;
  apiClient: ApiClient;
  onSelect: (id: string) => void;
  selected?: boolean;
  loading?: boolean;
  disabled?: boolean;
  unavailable?: boolean;
}

function fallbackIconForType(mediaType?: string): IconName {
  const mt = String(mediaType || "").toUpperCase();
  if (mt === "SERIES") return "series";
  if (mt === "ANIME") return "anime";
  if (mt === "LIVE") return "live";
  return "movies";
}

export function MediaCard(props: MediaCardProps) {
  const { item, apiClient, onSelect, selected, loading, disabled, unavailable } = props;
  const imgUrl = apiClient.artworkUrl(item.posterArtworkUrl, item.posterArtworkToken, 300);
  const [imgError, setImgError] = useState(false);

  useEffect(() => {
    setImgError(false);
  }, [imgUrl]);

  let progressPct = 0;
  if (item.resumePositionMs && item.durationMs && item.durationMs > 0) {
    progressPct = Math.min(100, Math.max(0, Math.round((item.resumePositionMs / item.durationMs) * 100)));
  }

  const isUnavailable = Boolean(unavailable || item.unavailable);
  const isDisabled = Boolean(disabled);
  const isLoading = Boolean(loading);

  const subParts: string[] = [];
  if (item.mediaType) subParts.push(item.mediaType);
  if (item.year) subParts.push(String(item.year));

  const badges =
    item.providerNames && item.providerNames.length > 0
      ? item.providerNames.slice(0, 2)
      : item.providerId && item.providerId !== "tmdb"
      ? [item.providerId]
      : [];

  let cardClass = "media-card focusable";
  if (selected) cardClass += " selected";
  if (isLoading) cardClass += " is-loading";
  if (isUnavailable) cardClass += " is-unavailable";
  if (isDisabled) cardClass += " is-disabled";

  return (
    <button
      type="button"
      class={cardClass}
      disabled={isDisabled}
      aria-label={item.title + (isUnavailable ? " (Metadata Only)" : "")}
      onClick={() => {
        if (!isDisabled) {
          onSelect(item.id || item.canonicalId);
        }
      }}
    >
      <div class="card-poster-wrap">
        {imgUrl && !imgError ? (
          <img
            src={imgUrl}
            alt={item.title}
            onError={() => setImgError(true)}
          />
        ) : (
          <div class="card-poster-fallback" aria-label="Poster unavailable">
            <span class="fallback-icon-wrap">
              <Icon name={fallbackIconForType(item.mediaType)} size={40} />
            </span>
            <span class="fallback-type">{item.mediaType || "MEDIA"}</span>
          </div>
        )}

        <div class="card-poster-vignette" aria-hidden="true" />

        {badges.length > 0 ? (
          <div class="card-badge-row">
            {badges.map((b) => (
              <span key={b} class="card-source-badge">
                {b}
              </span>
            ))}
          </div>
        ) : null}

        {isUnavailable ? (
          <div class="card-unavailable-pill">Check Sources</div>
        ) : null}

        {progressPct > 0 ? (
          <div class="card-progress-track">
            <div class="card-progress-fill" style={{ width: progressPct + "%" }} />
          </div>
        ) : null}
      </div>
      <div class="card-title">{item.title}</div>
      <div class="card-sub">{subParts.join(" • ") || "Stream"}</div>
    </button>
  );
}
