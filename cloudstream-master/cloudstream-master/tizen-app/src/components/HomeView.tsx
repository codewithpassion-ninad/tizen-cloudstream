import { h } from "preact";
import { useEffect, useState } from "preact/hooks";
import { ApiClient } from "../api/client";
import { HomeResponse } from "../api/types";
import { Icon } from "./Icons";
import { MediaCard } from "./MediaCard";

interface HomeViewProps {
  apiClient: ApiClient;
  homeData: HomeResponse | null;
  loading: boolean;
  error: string | null;
  onSelectTitle: (id: string) => void;
  onPlayHero: (id: string) => void;
  onRefresh: () => void;
  onOpenSettings: () => void;
}

export function HomeView(props: HomeViewProps) {
  const {
    apiClient,
    homeData,
    loading,
    error,
    onSelectTitle,
    onPlayHero,
    onRefresh,
    onOpenSettings
  } = props;

  const hero = homeData ? homeData.hero : null;
  const heroArt = hero
    ? apiClient.artworkUrl(
        hero.backdropArtworkUrl || hero.posterArtworkUrl,
        hero.backdropArtworkToken || hero.posterArtworkToken,
        1280
      )
    : "";
  const [heroImgError, setHeroImgError] = useState(false);

  useEffect(() => {
    setHeroImgError(false);
  }, [heroArt]);

  const populatedSections =
    homeData && homeData.sections
      ? homeData.sections.filter((sec) => sec.items && sec.items.length > 0)
      : [];

  return (
    <section id="view-home" class="view active">
      <header class="view-header">
        <div class="header-row">
          <div class="header-title-group">
            <h1>Discover</h1>
            {homeData && homeData.partialResults ? (
              <span
                id="home-partial-badge"
                class="partial-badge"
                title={
                  homeData.providerWarnings && homeData.providerWarnings.length > 0
                    ? homeData.providerWarnings.map((w) => w.providerId + ": " + w.message).join("; ")
                    : "Some providers did not respond in time"
                }
              >
                Partial catalog (some sources timed out)
              </span>
            ) : null}
          </div>
          <button type="button" class="focusable secondary-btn btn-with-icon" onClick={onRefresh}>
            <Icon name="refresh" size={18} />
            <span>{loading ? "Refreshing..." : "Refresh"}</span>
          </button>
        </div>
      </header>

      <div id="home-sections" class="scroll-area">
        {error ? (
          <div id="home-error-banner" class="status-banner error-banner" role="alert">
            <div class="status-banner-body">
              <strong>Unable to load catalog</strong>
              <p class="muted">{error}</p>
            </div>
            <div class="status-banner-actions">
              <button type="button" class="focusable primary-btn" onClick={onRefresh}>
                Retry
              </button>
              <button type="button" class="focusable secondary-btn" onClick={onOpenSettings}>
                Server Settings
              </button>
            </div>
          </div>
        ) : null}

        {loading && !homeData ? (
          <div id="home-skeletons" class="skeleton-container" aria-label="Loading home">
            <div class="skeleton-hero skeleton-shimmer" />
            <div class="skeleton-section-title skeleton-shimmer" />
            <div class="card-row">
              {[1, 2, 3, 4, 5, 6].map((n) => (
                <div key={n} class="skeleton-card">
                  <div class="skeleton-poster skeleton-shimmer" />
                  <div class="skeleton-line skeleton-shimmer" />
                  <div class="skeleton-line short skeleton-shimmer" />
                </div>
              ))}
            </div>
          </div>
        ) : null}

        {hero ? (
          <div class="hero-banner">
            {heroArt && !heroImgError ? (
              <img
                class="hero-art"
                src={heroArt}
                alt={hero.title}
                onError={() => setHeroImgError(true)}
              />
            ) : (
              <div class="hero-art-fallback" />
            )}
            <div class="hero-scrim">
              <div class="hero-badge">FEATURED • {hero.mediaType}</div>
              <h2 class="hero-title">{hero.title}</h2>
              <div class="hero-meta">
                <span>
                  {hero.providerNames && hero.providerNames.length > 0
                    ? hero.providerNames.join(", ")
                    : hero.providerId}
                </span>
                {hero.year ? <span> • {hero.year}</span> : null}
              </div>
              <div class="hero-actions">
                <button
                  type="button"
                  class="focusable primary-btn btn-with-icon"
                  onClick={() => onPlayHero(hero.id || hero.canonicalId)}
                >
                  <Icon name="play" size={18} />
                  <span>{hero.resumePositionMs && hero.resumePositionMs > 0 ? "Resume" : "Play Now"}</span>
                </button>
                <button
                  type="button"
                  class="focusable secondary-btn btn-with-icon"
                  onClick={() => onSelectTitle(hero.id || hero.canonicalId)}
                >
                  <Icon name="info" size={18} />
                  <span>More Info</span>
                </button>
              </div>
            </div>
          </div>
        ) : null}

        {populatedSections.length > 0 ? (
          populatedSections.map((sec) => (
            <div key={sec.id} class="section-block" data-section-id={sec.id}>
              <div class="section-header-row">
                <div class="section-title">{sec.title}</div>
                <div class="section-count muted">{sec.items.length} titles</div>
              </div>
              <div class="card-row">
                {sec.items.map((item) => (
                  <MediaCard
                    key={item.canonicalId + ":" + item.id}
                    item={item}
                    apiClient={apiClient}
                    onSelect={onSelectTitle}
                  />
                ))}
              </div>
            </div>
          ))
        ) : !loading && !error ? (
          <div class="empty-state-card empty-state-rich">
            <div class="empty-icon-circle" aria-hidden="true">
              <Icon name="compass" size={38} />
            </div>
            <h3>Connect a source to populate Home</h3>
            <p class="muted">
              Check your Companion Server URL or configure Jellyfin, Plex, or reviewed providers in Settings.
            </p>
            <div class="status-banner-actions">
              <button type="button" class="focusable primary-btn" onClick={onRefresh}>
                Retry
              </button>
              <button type="button" class="focusable secondary-btn" onClick={onOpenSettings}>
                Server Settings
              </button>
            </div>
          </div>
        ) : null}
      </div>
    </section>
  );
}
