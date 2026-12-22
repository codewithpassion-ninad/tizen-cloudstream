import { h } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import { ApiClient } from "../api/client";
import { EpisodeDto, MediaCardDto, TitleDetailsResponse, V4CastMember } from "../api/types";
import { Icon } from "./Icons";
import { MediaCard } from "./MediaCard";

interface DetailsViewProps {
  apiClient: ApiClient;
  details: TitleDetailsResponse | null;
  loading: boolean;
  error: string | null;
  onPlayTitle: (details: TitleDetailsResponse) => void;
  onPlayEpisode: (details: TitleDetailsResponse, ep: EpisodeDto) => void;
  onOpenSourcePicker: (details: TitleDetailsResponse) => void;
  onToggleWatchlist: (details: TitleDetailsResponse) => void;
  onToggleWatched: (details: TitleDetailsResponse, completed: boolean) => void;
  onSelectTitle: (canonicalId: string) => void;
  onBack: () => void;
  onToast?: (msg: string) => void;
}

function formatDuration(ms?: number | null): string {
  if (!ms || ms <= 0) return "";
  const totalMin = Math.round(ms / 60000);
  if (totalMin < 60) return totalMin + "m";
  const hrs = Math.floor(totalMin / 60);
  const mins = totalMin % 60;
  return hrs + "h " + mins + "m";
}

function makeMonogram(title: string): string {
  const words = (title || "?").trim().split(/\s+/).filter(Boolean);
  if (words.length >= 2) {
    return (words[0].charAt(0) + words[1].charAt(0)).toUpperCase();
  }
  return (title || "?").trim().slice(0, 2).toUpperCase();
}

function CastCard(props: { member: V4CastMember; apiClient: ApiClient }) {
  const { member, apiClient } = props;
  const imgUrl = member.profileArtworkUrl
    ? apiClient.artworkUrl(member.profileArtworkUrl, null, 180)
    : "";
  const [imgErr, setImgErr] = useState(false);

  useEffect(() => {
    setImgErr(false);
  }, [imgUrl]);

  return (
    <div class="cast-card cast-pill">
      <div class="cast-avatar-wrap">
        {imgUrl && !imgErr ? (
          <img
            class="cast-avatar-img"
            src={imgUrl}
            alt={member.name}
            onError={() => setImgErr(true)}
          />
        ) : (
          <div class="cast-avatar-fallback" aria-hidden="true">
            {makeMonogram(member.name)}
          </div>
        )}
      </div>
      <div class="cast-info">
        <div class="cast-name">{member.name}</div>
        {member.character ? <div class="cast-character muted">as {member.character}</div> : null}
      </div>
    </div>
  );
}

export function DetailsView(props: DetailsViewProps) {
  const {
    apiClient,
    details,
    loading,
    error,
    onPlayTitle,
    onPlayEpisode,
    onOpenSourcePicker,
    onToggleWatchlist,
    onToggleWatched,
    onSelectTitle,
    onBack,
    onToast
  } = props;

  const [posterError, setPosterError] = useState(false);
  const [backdropError, setBackdropError] = useState(false);
  const [selectedSeason, setSelectedSeason] = useState<number | null>(null);
  const [extraEpisodesBySeason, setExtraEpisodesBySeason] = useState<{ [season: number]: EpisodeDto[] }>({});
  const [loadingSeason, setLoadingSeason] = useState<number | null>(null);
  const [collectionParts, setCollectionParts] = useState<MediaCardDto[] | null>(null);
  const [loadingCollection, setLoadingCollection] = useState(false);

  const activeCanonicalIdRef = useRef<string | null>(details ? details.canonicalId : null);
  activeCanonicalIdRef.current = details ? details.canonicalId : null;
  const prevCanonicalIdRef = useRef<string | null>(null);

  useEffect(() => {
    const currentId = details ? details.canonicalId : null;
    const canonicalChanged = prevCanonicalIdRef.current !== currentId;
    prevCanonicalIdRef.current = currentId;

    setExtraEpisodesBySeason({});
    setLoadingSeason(null);

    const seasons: number[] = [];
    if (details) {
      if (details.seasonNumbers && details.seasonNumbers.length > 0) {
        for (let i = 0; i < details.seasonNumbers.length; i++) {
          const s = details.seasonNumbers[i];
          if (s > 0 && seasons.indexOf(s) === -1) seasons.push(s);
        }
      }
      if (details.episodes && details.episodes.length > 0) {
        for (let i = 0; i < details.episodes.length; i++) {
          const s = details.episodes[i].season;
          if (s != null && seasons.indexOf(s) === -1) {
            seasons.push(s);
          }
        }
      }
      seasons.sort((a, b) => a - b);
    }

    if (canonicalChanged) {
      setPosterError(false);
      setBackdropError(false);
      setCollectionParts(null);
      setLoadingCollection(false);
      setSelectedSeason(seasons.length > 0 ? seasons[0] : null);
    } else if (!details) {
      setSelectedSeason(null);
    } else if (
      selectedSeason === null ||
      (seasons.indexOf(selectedSeason) === -1) ||
      !details.episodes.some((ep) => ep.season === selectedSeason)
    ) {
      setSelectedSeason(seasons.length > 0 ? seasons[0] : null);
    }
  }, [details]);

  function handleSelectSeason(sNum: number) {
    setSelectedSeason(sNum);
    if (!details) return;
    if (loadingSeason === sNum) return;
    const alreadyInDetails = details.episodes.some((ep) => ep.season === sNum);
    const alreadyCached = Boolean(extraEpisodesBySeason[sNum]);
    if (!alreadyInDetails && !alreadyCached) {
      const reqId = details.canonicalId;
      setLoadingSeason(sNum);
      apiClient
        .getTitleSeasonV4(reqId, sNum)
        .then((eps) => {
          if (activeCanonicalIdRef.current !== reqId) return;
          setExtraEpisodesBySeason((prev) => {
            const next: { [season: number]: EpisodeDto[] } = {};
            for (const key in prev) {
              if (Object.prototype.hasOwnProperty.call(prev, key)) {
                next[key] = prev[key];
              }
            }
            next[sNum] = eps;
            return next;
          });
          setLoadingSeason((cur) => (cur === sNum ? null : cur));
        })
        .catch(() => {
          if (activeCanonicalIdRef.current !== reqId) return;
          setLoadingSeason((cur) => (cur === sNum ? null : cur));
        });
    }
  }

  if (loading) {
    return (
      <section id="view-details" class="view active">
        <div id="details-content" class="scroll-area">
          <div class="skeleton-hero skeleton-shimmer" />
          <div class="skeleton-section-title skeleton-shimmer" />
          <div class="skeleton-line skeleton-shimmer" />
          <div class="skeleton-line short skeleton-shimmer" />
        </div>
      </section>
    );
  }

  if (error || !details) {
    return (
      <section id="view-details" class="view active">
        <div id="details-content" class="scroll-area">
          <div class="status-banner error-banner" role="alert">
            <div class="status-banner-body">
              <strong>Unable to load title details</strong>
              <p class="muted">{error || "Title not found"}</p>
            </div>
            <div class="status-banner-actions">
              <button type="button" class="focusable secondary-btn btn-with-icon" onClick={onBack}>
                <Icon name="back" size={18} />
                <span>Back</span>
              </button>
            </div>
          </div>
        </div>
      </section>
    );
  }

  const posterUrl = apiClient.artworkUrl(details.posterArtworkUrl, details.posterArtworkToken, 400);
  const backdropUrl = apiClient.artworkUrl(
    details.backdropArtworkUrl || details.posterArtworkUrl,
    details.backdropArtworkToken || details.posterArtworkToken,
    1280
  );

  const tagParts: string[] = [];
  if (details.year) tagParts.push(String(details.year));
  if (details.durationMs) tagParts.push(formatDuration(details.durationMs));
  if (details.voteAverage && details.voteAverage > 0) {
    tagParts.push("Rating " + details.voteAverage.toFixed(1));
  }
  const genreList = details.genres && details.genres.length > 0 ? details.genres : details.tags;
  if (genreList && genreList.length > 0) {
    for (let i = 0; i < Math.min(4, genreList.length); i++) {
      tagParts.push(genreList[i]);
    }
  }

  const hasSources =
    (details.sources && details.sources.length > 0) ||
    (details.providers && details.providers.length > 0);
  const hasResume = details.resumePositionMs > 0;
  const rawAction = details.primaryAction || (hasResume ? "RESUME" : "PLAY");
  const isPlayable =
    rawAction === "PLAY" ||
    rawAction === "RESUME" ||
    rawAction === "CHOOSE_SOURCE" ||
    (hasSources && rawAction !== "UNAVAILABLE" && rawAction !== "TRAILER_ONLY");
  const isWatched =
    details.durationMs && details.durationMs > 0 && details.resumePositionMs >= details.durationMs * 0.9;
  const playLabel = !isPlayable
    ? "Unavailable"
    : rawAction === "RESUME" || hasResume
    ? "Resume"
    : "Play";

  const seasonNumbers: number[] = [];
  if (details.seasonNumbers && details.seasonNumbers.length > 0) {
    for (let i = 0; i < details.seasonNumbers.length; i++) {
      const s = details.seasonNumbers[i];
      if (s > 0 && seasonNumbers.indexOf(s) === -1) {
        seasonNumbers.push(s);
      }
    }
  }
  if (details.episodes && details.episodes.length > 0) {
    for (let i = 0; i < details.episodes.length; i++) {
      const s = details.episodes[i].season;
      if (s != null && seasonNumbers.indexOf(s) === -1) {
        seasonNumbers.push(s);
      }
    }
  }
  seasonNumbers.sort((a, b) => a - b);

  const visibleEpisodes =
    selectedSeason !== null
      ? (extraEpisodesBySeason[selectedSeason] ||
          details.episodes.filter((ep) => ep.season === selectedSeason))
      : details.episodes;

  const nextUp = details.nextUpEpisode || null;
  const nextUpPct =
    nextUp && nextUp.resumePositionMs > 0 && nextUp.durationMs && nextUp.durationMs > 0
      ? Math.min(100, Math.round((nextUp.resumePositionMs / nextUp.durationMs) * 100))
      : 0;

  return (
    <section id="view-details" class="view active details-view-shell">
      {backdropUrl && !backdropError ? (
        <div class="details-backdrop-wrap" aria-hidden="true">
          <img
            class="details-backdrop-img"
            src={backdropUrl}
            alt=""
            onError={() => setBackdropError(true)}
          />
          <div class="details-backdrop-scrim" />
        </div>
      ) : null}

      <div id="details-content" class="scroll-area details-foreground">
        <div class="details-hero">
          {posterUrl && !posterError ? (
            <img
              class="details-poster"
              src={posterUrl}
              alt={details.title}
              onError={() => setPosterError(true)}
            />
          ) : (
            <div class="details-poster details-poster-fallback">
              {makeMonogram(details.title)}
            </div>
          )}

          <div class="details-meta">
            <div class="browse-eyebrow details-eyebrow">
              {details.mediaType || "TITLE"}
              {seasonNumbers.length > 0 ? " • " + seasonNumbers.length + (seasonNumbers.length === 1 ? " SEASON" : " SEASONS") : ""}
            </div>
            <h1>{details.title}</h1>
            <div class="details-tags">
              {tagParts.length > 0 ? tagParts.join(" • ") : details.mediaType}
            </div>

            {details.providers && details.providers.length > 0 ? (
              <div class="chip-row details-provider-row">
                {details.providers.map((p) => (
                  <span key={p.id} class="card-source-badge details-provider-badge">
                    {p.name}
                  </span>
                ))}
              </div>
            ) : null}

            <p class="details-plot">{details.plot || "No description available."}</p>

            <div class="details-actions">
              <button
                id="btn-details-play"
                type="button"
                class={"focusable btn-with-icon " + (isPlayable ? "primary-btn" : "secondary-btn is-unavailable")}
                disabled={!isPlayable}
                onClick={() => {
                  if (isPlayable) onPlayTitle(details);
                }}
              >
                <Icon name="play" size={18} />
                <span>{playLabel}</span>
              </button>

              <button
                id="btn-choose-source"
                type="button"
                class="focusable secondary-btn btn-with-icon"
                onClick={() => onOpenSourcePicker(details)}
              >
                <Icon name="layers" size={18} />
                <span>Choose Source</span>
              </button>

              <button
                id="btn-toggle-watchlist"
                type="button"
                class={"focusable secondary-btn btn-with-icon" + (details.inWatchlist ? " selected" : "")}
                onClick={() => onToggleWatchlist(details)}
              >
                <Icon name={details.inWatchlist ? "check" : "bookmark"} size={18} />
                <span>{details.inWatchlist ? "In My List" : "My List"}</span>
              </button>

              <button
                id="btn-toggle-watched"
                type="button"
                class="focusable secondary-btn btn-with-icon"
                onClick={() => onToggleWatched(details, !isWatched)}
              >
                <Icon name="check" size={18} />
                <span>{isWatched ? "Mark Unwatched" : "Mark Watched"}</span>
              </button>

              <button type="button" class="focusable secondary-btn btn-with-icon" onClick={onBack}>
                <Icon name="back" size={18} />
                <span>Back</span>
              </button>
            </div>
          </div>
        </div>

        {nextUp ? (
          <div class="section-block">
            <div class="next-up-card">
              <div class="next-up-body">
                <div class="next-up-eyebrow">NEXT UP</div>
                <div class="next-up-title">
                  {nextUp.season != null ? "S" + nextUp.season + " " : ""}
                  {nextUp.episode != null ? "E" + nextUp.episode + " — " : ""}
                  {nextUp.title}
                </div>
                {nextUp.overview ? <p class="next-up-overview muted">{nextUp.overview}</p> : null}
                {nextUpPct > 0 ? (
                  <div class="next-up-progress-wrap">
                    <div class="next-up-progress-track">
                      <div class="next-up-progress-fill" style={{ width: nextUpPct + "%" }} />
                    </div>
                    <span class="next-up-pct">{nextUpPct}% watched</span>
                  </div>
                ) : null}
              </div>
              <button
                id="btn-next-up-play"
                type="button"
                class="focusable primary-btn btn-with-icon"
                onClick={() => onPlayEpisode(details, nextUp)}
              >
                <Icon name="play" size={18} />
                <span>{nextUpPct > 0 ? "Resume Episode" : "Play Episode"}</span>
              </button>
            </div>
          </div>
        ) : null}

        {(details.episodes && details.episodes.length > 0) || seasonNumbers.length > 0 ? (
          <div class="section-block">
            <div class="section-header-row">
              <div class="section-title">Seasons &amp; Episodes</div>
              <div class="section-count muted">{visibleEpisodes.length} episodes</div>
            </div>

            {seasonNumbers.length > 1 ? (
              <div class="chip-row details-season-tabs" aria-label="Seasons">
                {seasonNumbers.map((sNum) => (
                  <button
                    key={sNum}
                    type="button"
                    class={"focusable chip-btn" + (selectedSeason === sNum ? " selected" : "")}
                    onClick={() => handleSelectSeason(sNum)}
                  >
                    Season {sNum}
                  </button>
                ))}
              </div>
            ) : null}

            {loadingSeason !== null ? (
              <div class="episode-loading-hint muted">Loading Season {loadingSeason}...</div>
            ) : null}

            <div class="episode-list">
              {visibleEpisodes.map((ep, idx) => {
                const epNumLabel =
                  ep.episode != null
                    ? "E" + (ep.episode < 10 ? "0" + ep.episode : ep.episode)
                    : String(idx + 1);
                let titleLabel = "";
                if (ep.season != null) titleLabel += "S" + ep.season + " ";
                if (ep.episode != null) titleLabel += "E" + ep.episode + " - ";
                titleLabel += ep.title || "Episode";
                const epPct =
                  ep.resumePositionMs > 0 && ep.durationMs && ep.durationMs > 0
                    ? Math.min(100, Math.round((ep.resumePositionMs / ep.durationMs) * 100))
                    : 0;
                const epCompleted = Boolean(ep.completed) || epPct >= 90;
                return (
                  <button
                    key={ep.id}
                    type="button"
                    class="episode-btn focusable"
                    onClick={() => onPlayEpisode(details, ep)}
                  >
                    <div class="episode-num-badge">{epNumLabel}</div>
                    <div class="episode-main">
                      <span class="episode-title-text">{titleLabel}</span>
                      {ep.overview ? <span class="episode-overview">{ep.overview}</span> : null}
                      {epPct > 0 && !epCompleted ? (
                        <div class="episode-progress-track">
                          <div class="episode-progress-fill" style={{ width: epPct + "%" }} />
                        </div>
                      ) : null}
                    </div>
                    <span class={"episode-meta" + (epCompleted ? " is-watched" : "")}>
                      {epCompleted
                        ? "Watched"
                        : epPct > 0
                        ? epPct + "% watched"
                        : formatDuration(ep.durationMs)}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        ) : null}

        {details.trailers && details.trailers.length > 0 ? (
          <div class="section-block">
            <div class="section-header-row">
              <div class="section-title">Trailers &amp; Clips</div>
              <div class="section-count muted">{details.trailers.length} clips</div>
            </div>
            <div class="chip-row">
              {details.trailers.slice(0, 6).map((tr) => (
                <button
                  key={tr.id}
                  type="button"
                  class="focusable chip-btn btn-with-icon"
                  onClick={() => {
                    if (!tr.externalUrl) return;
                    let opened = false;
                    if (typeof window !== "undefined" && typeof window.open === "function") {
                      try {
                        const win = window.open(tr.externalUrl, "_blank");
                        opened = Boolean(win);
                      } catch (e) {
                        opened = false;
                      }
                    }
                    if (!opened && onToast) {
                      onToast("External trailer: " + tr.externalUrl);
                    }
                  }}
                >
                  <Icon name="film" size={16} />
                  <span>[{tr.assetType}] {tr.name} ({tr.site})</span>
                </button>
              ))}
            </div>
          </div>
        ) : null}

        {details.cast && details.cast.length > 0 ? (
          <div class="section-block">
            <div class="section-header-row">
              <div class="section-title">Cast</div>
              <div class="section-count muted">{Math.min(10, details.cast.length)} billed</div>
            </div>
            <div class="cast-row">
              {details.cast.slice(0, 10).map((c) => (
                <CastCard key={c.name + ":" + (c.character || "")} member={c} apiClient={apiClient} />
              ))}
            </div>
          </div>
        ) : null}

        {details.collectionId && (collectionParts === null || loadingCollection || collectionParts.length > 0) ? (
          <div class="section-block">
            <div class="section-header-row">
              <div class="section-title">Collection: {details.collectionName || "Franchise"}</div>
              {collectionParts ? (
                <div class="section-count muted">{collectionParts.length} titles</div>
              ) : null}
            </div>
            {collectionParts === null ? (
              <button
                type="button"
                class="focusable secondary-btn btn-with-icon"
                disabled={loadingCollection}
                onClick={() => {
                  if (!details.collectionId || loadingCollection) return;
                  const reqId = details.canonicalId;
                  setLoadingCollection(true);
                  apiClient
                    .getCollectionDetailsV4(details.collectionId)
                    .then((col) => {
                      if (activeCanonicalIdRef.current !== reqId) return;
                      setCollectionParts(col && col.parts ? col.parts : []);
                      setLoadingCollection(false);
                    })
                    .catch(() => {
                      if (activeCanonicalIdRef.current !== reqId) return;
                      setCollectionParts([]);
                      setLoadingCollection(false);
                    });
                }}
              >
                <Icon name="compass" size={18} />
                <span>{loadingCollection ? "Loading Collection..." : "Explore Collection"}</span>
              </button>
            ) : collectionParts.length > 0 ? (
              <div class="card-row">
                {collectionParts.map((part) => (
                  <MediaCard
                    key={part.canonicalId}
                    item={part}
                    apiClient={apiClient}
                    onSelect={onSelectTitle}
                  />
                ))}
              </div>
            ) : null}
          </div>
        ) : null}

        {details.similar && details.similar.length > 0 ? (
          <div class="section-block">
            <div class="section-header-row">
              <div class="section-title">More Like This</div>
              <div class="section-count muted">{Math.min(12, details.similar.length)} titles</div>
            </div>
            <div class="card-row">
              {details.similar.slice(0, 12).map((sim) => (
                <MediaCard
                  key={sim.canonicalId + ":" + sim.id}
                  item={sim}
                  apiClient={apiClient}
                  onSelect={onSelectTitle}
                />
              ))}
            </div>
          </div>
        ) : null}

        {details.attribution ? (
          <p class="muted details-attribution">{details.attribution}</p>
        ) : null}
      </div>
    </section>
  );
}
