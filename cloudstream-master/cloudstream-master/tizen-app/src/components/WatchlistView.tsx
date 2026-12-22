import { h } from "preact";
import { ApiClient } from "../api/client";
import { WatchlistItemDto } from "../api/types";
import { Icon } from "./Icons";
import { MediaCard } from "./MediaCard";

interface WatchlistViewProps {
  apiClient: ApiClient;
  items: WatchlistItemDto[];
  loading: boolean;
  error: string | null;
  onSelectTitle: (canonicalId: string) => void;
  onRemove: (canonicalId: string) => void;
  onRefresh: () => void;
  onExplore?: () => void;
}

export function WatchlistView(props: WatchlistViewProps) {
  const { apiClient, items, loading, error, onSelectTitle, onRemove, onRefresh, onExplore } = props;

  return (
    <section id="view-watchlist" class="view active">
      <header class="view-header">
        <div class="header-row">
          <div>
            <h1>My List</h1>
            <p class="muted view-subtitle">Your saved movies, series, and anime in one personal collection.</p>
          </div>
          <button type="button" class="focusable secondary-btn" onClick={onRefresh}>
            Refresh
          </button>
        </div>
      </header>

      <div class="scroll-area">
        {error ? (
          <div class="status-banner error-banner" role="alert">
            <div class="status-banner-body">
              <strong>Failed to load My List</strong>
              <p class="muted">{error}</p>
            </div>
            <div class="status-banner-actions">
              <button type="button" class="focusable primary-btn" onClick={onRefresh}>
                Retry
              </button>
            </div>
          </div>
        ) : null}

        {loading ? (
          <div class="grid-area">
            {[1, 2, 3, 4, 5, 6].map((n) => (
              <div key={n} class="skeleton-card">
                <div class="skeleton-poster skeleton-shimmer" />
                <div class="skeleton-line skeleton-shimmer" />
                <div class="skeleton-line short skeleton-shimmer" />
              </div>
            ))}
          </div>
        ) : null}

        {!loading && !error && items.length === 0 ? (
          <div class="empty-state-card empty-state-rich">
            <div class="empty-icon-circle" aria-hidden="true">
              <Icon name="bookmark" size={38} />
            </div>
            <h3>Start building your watchlist</h3>
            <p class="muted">
              Save any movie, series, or anime from its details page to keep it ready for your next watch night.
            </p>
            {onExplore ? (
              <button type="button" class="focusable primary-btn" onClick={onExplore}>
                Discover Titles
              </button>
            ) : null}
          </div>
        ) : null}

        {!loading && !error && items.length > 0 ? (
          <div class="grid-area">
            {items.map((item) => (
              <div key={item.canonicalId} class="watchlist-card-wrap">
                <MediaCard
                  item={{
                    id: item.canonicalId,
                    canonicalId: item.canonicalId,
                    providerId: item.canonicalId.split(":")[0] || "library",
                    mediaId: item.canonicalId,
                    title: item.title,
                    mediaType: item.mediaType,
                    posterArtworkToken: item.posterArtworkToken,
                    posterArtworkUrl: item.posterArtworkUrl
                  }}
                  apiClient={apiClient}
                  onSelect={onSelectTitle}
                />
                <button
                  type="button"
                  class="focusable secondary-btn watchlist-remove-btn"
                  onClick={() => onRemove(item.canonicalId)}
                >
                  Remove
                </button>
              </div>
            ))}
          </div>
        ) : null}
      </div>
    </section>
  );
}
