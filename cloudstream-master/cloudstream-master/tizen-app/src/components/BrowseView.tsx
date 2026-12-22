import { h } from "preact";
import { useCallback, useEffect, useState } from "preact/hooks";
import { ApiClient } from "../api/client";
import { HealthResponse, MediaCardDto } from "../api/types";
import { Icon } from "./Icons";
import { MediaCard } from "./MediaCard";

interface BrowseViewProps {
  apiClient: ApiClient;
  mediaType: "MOVIE" | "SERIES" | "ANIME" | "LIVE";
  title: string;
  region: string;
  health: HealthResponse | null;
  onSelectTitle: (id: string) => void;
  onOpenSettings: () => void;
}

const MOVIE_GENRES = ["", "Action", "Comedy", "Drama", "Sci-Fi", "Documentary"];
const SERIES_GENRES = ["", "Drama", "Comedy", "Action", "Sci-Fi", "Documentary"];
const ANIME_GENRES = ["", "Action", "Adventure", "Fantasy", "Comedy", "Sci-Fi", "Drama"];
const YEAR_OPTIONS = [
  { label: "All Years", value: "" },
  { label: "2025", value: "2025" },
  { label: "2024", value: "2024" },
  { label: "2023", value: "2023" },
  { label: "2020+", value: "2020" }
];

export function BrowseView(props: BrowseViewProps) {
  const { apiClient, mediaType, title, region, health, onSelectTitle, onOpenSettings } = props;
  const [genre, setGenre] = useState("");
  const [year, setYear] = useState("");
  const [providerId, setProviderId] = useState("");
  const [showMoreFilters, setShowMoreFilters] = useState(false);
  const [page, setPage] = useState(1);
  const [items, setItems] = useState<MediaCardDto[]>([]);
  const [hasMore, setHasMore] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadBrowse = useCallback(
    (targetPage: number, targetGenre: string, targetYear: string, targetProvider: string) => {
      setLoading(true);
      setError(null);
      apiClient
        .browseV4({
          type: mediaType,
          genre: targetGenre,
          year: targetYear,
          providerId: targetProvider,
          page: targetPage,
          region: region
        })
        .then((res) => {
          setItems(res.items || []);
          setPage(res.page || targetPage);
          setHasMore(Boolean(res.hasMore));
          setLoading(false);
        })
        .catch((err) => {
          setError(err instanceof Error ? err.message : String(err));
          setLoading(false);
        });
    },
    [apiClient, mediaType, region]
  );

  useEffect(() => {
    setGenre("");
    setYear("");
    setProviderId("");
    setShowMoreFilters(false);
    setPage(1);
    loadBrowse(1, "", "", "");
  }, [mediaType, region, loadBrowse]);

  const enabledProviders =
    health && health.providers
      ? health.providers.filter(
          (p) => p.enabled && String(p.kind || "").toUpperCase() !== "METADATA"
        )
      : [];

  const isLive = mediaType === "LIVE";
  const isAnime = mediaType === "ANIME";
  const isSeries = mediaType === "SERIES";

  const genreOptions = isAnime ? ANIME_GENRES : isSeries ? SERIES_GENRES : MOVIE_GENRES;
  const eyebrow = isLive
    ? "LIVE CHANNELS"
    : isAnime
    ? "ANIME HUB"
    : isSeries
    ? "SERIES COLLECTION"
    : "CINEMA CATALOG";
  const subtitle = isLive
    ? "Authorized live streams and broadcast channels from connected providers."
    : isAnime
    ? "Curated anime series, films, and seasonal releases across enabled providers."
    : isSeries
    ? "Serialized shows with season hierarchies, episode tracking, and resume progress."
    : "Feature films ranked for your Samsung 1080p playback profile.";

  return (
    <section
      id={"view-browse-" + mediaType.toLowerCase()}
      class={"view active browse-theme-" + mediaType.toLowerCase()}
    >
      <header class="view-header browse-header">
        <div class="header-row">
          <div>
            <div class={"browse-eyebrow browse-eyebrow-" + mediaType.toLowerCase()}>{eyebrow}</div>
            <h1>{title}</h1>
            <p class="muted view-subtitle">{subtitle}</p>
          </div>
          <div class="header-actions-group">
            {!isLive ? (
              <button
                type="button"
                class={"focusable secondary-btn" + (showMoreFilters ? " selected" : "")}
                onClick={() => setShowMoreFilters((prev) => !prev)}
              >
                {showMoreFilters ? "Hide Filters" : "Filters"}
              </button>
            ) : null}
            <button
              type="button"
              class="focusable secondary-btn btn-with-icon"
              onClick={() => loadBrowse(page, genre, year, providerId)}
            >
              <Icon name="refresh" size={18} />
              <span>Refresh</span>
            </button>
          </div>
        </div>

        {!isLive ? (
          <div class="filter-bar">
            <div class="chip-row" aria-label="Genre filter">
              {genreOptions.map((g) => (
                <button
                  key={g || "all-genres"}
                  type="button"
                  class={"focusable chip-btn" + (genre === g ? " selected" : "")}
                  onClick={() => {
                    setGenre(g);
                    loadBrowse(1, g, year, providerId);
                  }}
                >
                  {g || "All Genres"}
                </button>
              ))}
            </div>

            {showMoreFilters ? (
              <div class="filter-drawer-panel">
                <div class="chip-row" aria-label="Year filter">
                  {YEAR_OPTIONS.map((y) => (
                    <button
                      key={y.label}
                      type="button"
                      class={"focusable chip-btn chip-sm" + (year === y.value ? " selected" : "")}
                      onClick={() => {
                        setYear(y.value);
                        loadBrowse(1, genre, y.value, providerId);
                      }}
                    >
                      {y.label}
                    </button>
                  ))}
                </div>

                {enabledProviders.length > 1 ? (
                  <div class="chip-row" aria-label="Provider filter" style={{ marginTop: "10px" }}>
                    <button
                      type="button"
                      class={"focusable chip-btn chip-sm" + (providerId === "" ? " selected" : "")}
                      onClick={() => {
                        setProviderId("");
                        loadBrowse(1, genre, year, "");
                      }}
                    >
                      All Sources
                    </button>
                    {enabledProviders.map((p) => (
                      <button
                        key={p.id}
                        type="button"
                        class={"focusable chip-btn chip-sm" + (providerId === p.id ? " selected" : "")}
                        onClick={() => {
                          setProviderId(p.id);
                          loadBrowse(1, genre, year, p.id);
                        }}
                      >
                        {p.name}
                      </button>
                    ))}
                  </div>
                ) : null}
              </div>
            ) : null}
          </div>
        ) : null}
      </header>

      <div class="scroll-area">
        {error ? (
          <div class="status-banner error-banner" role="alert">
            <div class="status-banner-body">
              <strong>Failed to load {title}</strong>
              <p class="muted">{error}</p>
            </div>
            <div class="status-banner-actions">
              <button
                type="button"
                class="focusable primary-btn"
                onClick={() => loadBrowse(page, genre, year, providerId)}
              >
                Retry
              </button>
              <button type="button" class="focusable secondary-btn" onClick={onOpenSettings}>
                Server Settings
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
              <Icon
                name={isLive ? "live" : isAnime ? "anime" : isSeries ? "series" : "movies"}
                size={38}
              />
            </div>
            <h3>
              {isLive
                ? "No live channels connected yet"
                : "No " + title.toLowerCase() + " found for these filters"}
            </h3>
            <p class="muted">
              {isLive
                ? "Enable an authorized Live provider in the Companion Server Admin panel to stream live channels here."
                : "Try clearing filters or connect a personal media server (Jellyfin / Plex) in Settings to expand your catalog."}
            </p>
            <div class="status-banner-actions">
              {!isLive ? (
                <button
                  type="button"
                  class="focusable primary-btn"
                  onClick={() => {
                    setGenre("");
                    setYear("");
                    setProviderId("");
                    loadBrowse(1, "", "", "");
                  }}
                >
                  Reset Filters
                </button>
              ) : null}
              <button type="button" class="focusable secondary-btn" onClick={onOpenSettings}>
                Server Settings
              </button>
            </div>
          </div>
        ) : null}

        {!loading && !error && items.length > 0 ? (
          <div>
            <div class="grid-area">
              {items.map((item) => (
                <MediaCard
                  key={item.canonicalId + ":" + item.id}
                  item={item}
                  apiClient={apiClient}
                  onSelect={onSelectTitle}
                />
              ))}
            </div>
            <div class="pagination-bar">
              <button
                type="button"
                class="focusable secondary-btn"
                disabled={page <= 1}
                onClick={() => loadBrowse(page - 1, genre, year, providerId)}
              >
                Previous
              </button>
              <span class="pagination-label">Page {page}</span>
              <button
                type="button"
                class="focusable secondary-btn"
                disabled={!hasMore}
                onClick={() => loadBrowse(page + 1, genre, year, providerId)}
              >
                Next
              </button>
            </div>
          </div>
        ) : null}
      </div>
    </section>
  );
}
