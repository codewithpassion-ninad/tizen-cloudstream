import {
  BrowseResponse,
  EpisodeDto,
  ErrorResponse,
  HealthResponse,
  HistoryProgressRequest,
  HistoryProgressResponse,
  HistoryWatchedRequest,
  HomeResponse,
  LibraryCollectionDto,
  LibrarySyncResultDto,
  MediaCardDto,
  PlaybackCloseResponse,
  PlaybackResolveRequest,
  PlaybackResolveResponse,
  ProfileDto,
  ProfilePreferences,
  ProfilePreferencesUpdateRequest,
  ProfilesResponse,
  SearchResponse,
  SubtitleAppearance,
  SubtitleCue,
  TelemetryLogRequest,
  TitleDetailsResponse,
  V4CastMember,
  V4CollectionDetails,
  V4Envelope,
  V4LibraryResponse,
  V4LiveChannelsResponse,
  V4OfferItem,
  V4PersonDetails,
  V4PersonResult,
  V4ProviderWarning,
  V4TitleSourceDto,
  V4TrailerItem,
  WatchlistAddRequest,
  WatchlistItemDto
} from "./types";

const STORAGE_KEY = "cs_tizen_server_url";
const PREFS_STORAGE_KEY = "cs_tizen_preferences";
const SEARCH_HISTORY_KEY = "cs_tizen_search_history";
const DEFAULT_PORT = "8095";

export const DEFAULT_SUBTITLE_APPEARANCE: SubtitleAppearance = {
  fontSize: "medium",
  color: "#FFFFFF",
  background: "translucent",
  defaultDelayMs: 0
};

export const DEFAULT_PROFILE_PREFERENCES: ProfilePreferences = {
  region: "IN",
  preferredLang: "en",
  subtitleLang: "en",
  autoplayNext: true,
  subtitle: { ...DEFAULT_SUBTITLE_APPEARANCE }
};

export function loadLocalPreferences(): ProfilePreferences {
  try {
    if (typeof window !== "undefined" && window.localStorage) {
      const raw = window.localStorage.getItem(PREFS_STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Partial<ProfilePreferences>;
        return mergePreferences(DEFAULT_PROFILE_PREFERENCES, parsed);
      }
    }
  } catch (e) {
    // Ignore storage parse failure
  }
  return {
    ...DEFAULT_PROFILE_PREFERENCES,
    subtitle: { ...DEFAULT_SUBTITLE_APPEARANCE }
  };
}

export function saveLocalPreferences(prefs: ProfilePreferences): void {
  try {
    if (typeof window !== "undefined" && window.localStorage) {
      window.localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(prefs));
    }
  } catch (e) {
    // Ignore storage failure
  }
}

export function parseProfilePreferences(profile: ProfileDto | null): ProfilePreferences {
  const local = loadLocalPreferences();
  if (!profile) return local;
  let parsedStyle: Partial<ProfilePreferences & SubtitleAppearance> = {};
  if (profile.subtitleStyle) {
    try {
      parsedStyle = JSON.parse(profile.subtitleStyle) as Partial<ProfilePreferences & SubtitleAppearance>;
    } catch (e) {
      parsedStyle = {};
    }
  }
  const subRaw = (parsedStyle as { subtitle?: Partial<SubtitleAppearance> }).subtitle || parsedStyle;
  return {
    region: parsedStyle.region || local.region || "IN",
    preferredLang: profile.preferredLang || local.preferredLang || "en",
    subtitleLang: profile.subtitleLang !== undefined && profile.subtitleLang !== null
      ? profile.subtitleLang
      : local.subtitleLang,
    autoplayNext:
      typeof parsedStyle.autoplayNext === "boolean" ? parsedStyle.autoplayNext : local.autoplayNext,
    subtitle: {
      fontSize:
        subRaw.fontSize === "small" || subRaw.fontSize === "large" ? subRaw.fontSize : local.subtitle.fontSize,
      color: typeof subRaw.color === "string" && subRaw.color ? subRaw.color : local.subtitle.color,
      background:
        subRaw.background === "none" || subRaw.background === "solid"
          ? subRaw.background
          : subRaw.background === "translucent"
          ? "translucent"
          : local.subtitle.background,
      defaultDelayMs:
        typeof subRaw.defaultDelayMs === "number" && !isNaN(subRaw.defaultDelayMs)
          ? subRaw.defaultDelayMs
          : local.subtitle.defaultDelayMs
    }
  };
}

function mergePreferences(
  base: ProfilePreferences,
  patch: Partial<ProfilePreferences>
): ProfilePreferences {
  return {
    region: patch.region || base.region,
    preferredLang: patch.preferredLang || base.preferredLang,
    subtitleLang: patch.subtitleLang !== undefined ? patch.subtitleLang : base.subtitleLang,
    autoplayNext: typeof patch.autoplayNext === "boolean" ? patch.autoplayNext : base.autoplayNext,
    subtitle: {
      fontSize:
        patch.subtitle && (patch.subtitle.fontSize === "small" || patch.subtitle.fontSize === "large" || patch.subtitle.fontSize === "medium")
          ? patch.subtitle.fontSize
          : base.subtitle.fontSize,
      color: patch.subtitle && patch.subtitle.color ? patch.subtitle.color : base.subtitle.color,
      background:
        patch.subtitle &&
        (patch.subtitle.background === "none" ||
          patch.subtitle.background === "translucent" ||
          patch.subtitle.background === "solid")
          ? patch.subtitle.background
          : base.subtitle.background,
      defaultDelayMs:
        patch.subtitle && typeof patch.subtitle.defaultDelayMs === "number"
          ? patch.subtitle.defaultDelayMs
          : base.subtitle.defaultDelayMs
    }
  };
}

export function loadSearchHistory(): string[] {
  try {
    if (typeof window !== "undefined" && window.localStorage) {
      const raw = window.localStorage.getItem(SEARCH_HISTORY_KEY);
      if (raw) {
        const arr = JSON.parse(raw);
        if (Array.isArray(arr)) {
          return arr.filter((x) => typeof x === "string" && x.trim().length > 0).slice(0, 8);
        }
      }
    }
  } catch (e) {
    // Ignore storage error
  }
  return [];
}

export function pushSearchHistory(query: string): string[] {
  const clean = query.trim();
  if (!clean) return loadSearchHistory();
  const prev = loadSearchHistory().filter((q) => q.toLowerCase() !== clean.toLowerCase());
  const next = [clean].concat(prev).slice(0, 8);
  try {
    if (typeof window !== "undefined" && window.localStorage) {
      window.localStorage.setItem(SEARCH_HISTORY_KEY, JSON.stringify(next));
    }
  } catch (e) {
    // Ignore storage error
  }
  return next;
}

export function clearSearchHistory(): void {
  try {
    if (typeof window !== "undefined" && window.localStorage) {
      window.localStorage.removeItem(SEARCH_HISTORY_KEY);
    }
  } catch (e) {
    // Ignore storage error
  }
}

export function detectInitialServerUrl(): string {
  try {
    if (typeof window !== "undefined" && window.localStorage) {
      const saved = window.localStorage.getItem(STORAGE_KEY);
      if (saved && saved.trim()) {
        return saved.trim().replace(/\/+$/, "");
      }
    }
  } catch (e) {
    // Ignore storage errors
  }

  if (
    typeof window !== "undefined" &&
    window.location &&
    window.location.protocol &&
    window.location.protocol.indexOf("http") === 0 &&
    window.location.hostname
  ) {
    return window.location.origin.replace(/\/+$/, "");
  }

  return "http://192.168.1.100:" + DEFAULT_PORT;
}

export function saveServerUrl(url: string): string {
  const normalized = url.trim().replace(/\/+$/, "");
  try {
    if (typeof window !== "undefined" && window.localStorage) {
      window.localStorage.setItem(STORAGE_KEY, normalized);
    }
  } catch (e) {
    // Ignore storage errors
  }
  return normalized;
}

export class ApiError extends Error {
  public readonly status: number;
  public readonly code?: string | null;
  public readonly details?: string[];

  constructor(status: number, message: string, code?: string | null, details?: string[]) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export class ApiClient {
  private serverUrl: string;
  private fetchImpl: typeof fetch;

  constructor(serverUrl?: string, fetchImpl?: typeof fetch) {
    this.serverUrl = (serverUrl || detectInitialServerUrl()).replace(/\/+$/, "");
    this.fetchImpl =
      fetchImpl ||
      (typeof fetch !== "undefined"
        ? typeof window !== "undefined"
          ? fetch.bind(window)
          : fetch
        : () => {
            throw new Error("fetch unavailable");
          });
  }

  public getServerUrl(): string {
    return this.serverUrl;
  }

  public setServerUrl(url: string): void {
    this.serverUrl = url.trim().replace(/\/+$/, "");
  }

  public resolveUrl(pathOrUrl: string): string {
    if (!pathOrUrl) return "";
    if (/^https?:\/\//i.test(pathOrUrl)) return pathOrUrl;
    const path = pathOrUrl.charAt(0) === "/" ? pathOrUrl : "/" + pathOrUrl;
    return this.serverUrl + path;
  }

  public artworkUrl(artworkUrl?: string | null, artworkToken?: string | null, width = 300): string {
    if (artworkUrl) {
      return this.resolveUrl(artworkUrl);
    }
    if (artworkToken) {
      return this.resolveUrl("/api/v2/artwork/" + encodeURIComponent(artworkToken) + "?w=" + width);
    }
    return "";
  }

  private async request<T>(path: string, init?: RequestInit): Promise<T> {
    const url = this.resolveUrl(path);
    const res = await this.fetchImpl(url, init);
    if (!res.ok) {
      let message = "HTTP " + res.status;
      let code: string | null | undefined = null;
      let details: string[] | undefined = undefined;
      try {
        const text = await res.text();
        if (text) {
          try {
            const parsed = JSON.parse(text) as {
              error?: string | { code?: string; message?: string; details?: string[] };
              code?: string | null;
              details?: string[];
              meta?: unknown;
            };
            if (parsed && typeof parsed.error === "string") {
              message = parsed.error;
              code = parsed.code;
              if (Array.isArray(parsed.details)) {
                details = parsed.details;
              }
            } else if (parsed && parsed.error && typeof parsed.error === "object") {
              const errObj = parsed.error as {
                code?: string;
                message?: string;
                details?: string[];
              };
              message = errObj.message || message;
              code = errObj.code || parsed.code || null;
              if (Array.isArray(errObj.details)) {
                details = errObj.details;
              } else if (Array.isArray(parsed.details)) {
                details = parsed.details;
              }
            } else {
              message = text;
            }
          } catch (jsonErr) {
            message = text;
          }
        }
      } catch (readErr) {
        // Ignore body read failure
      }
      throw new ApiError(res.status, message, code, details);
    }
    return (await res.json()) as T;
  }

  public getHealth(): Promise<HealthResponse> {
    return this.request<HealthResponse>("/api/v2/health");
  }

  public getProfiles(): Promise<ProfilesResponse> {
    return this.request<ProfilesResponse>("/api/v2/profiles");
  }

  public getHome(profileId = "default"): Promise<HomeResponse> {
    return this.request<HomeResponse>(
      "/api/v2/home?profileId=" + encodeURIComponent(profileId)
    );
  }

  public async getHomeV4(profileId = "default", region = "IN"): Promise<HomeResponse> {
    const env = await this.request<
      V4Envelope<{
        profileId: string;
        region: string;
        hero?: V4SearchItemRaw | null;
        sections: Array<{ id: string; title: string; kind: string; items: V4SearchItemRaw[] }>;
        partialResults?: boolean;
        providerWarnings?: V4ProviderWarning[];
      }>
    >("/api/v4/home?profileId=" + encodeURIComponent(profileId) + "&region=" + encodeURIComponent(region));
    if (!env.data) throw new ApiError(500, env.error ? env.error.message : "Empty v4 home response");
    const nonEmptySections = (env.data.sections || [])
      .map((s) => ({
        id: s.id,
        title: s.title,
        kind: s.kind,
        items: (s.items || []).map(mapV4ItemToCard)
      }))
      .filter((s) => s.items.length > 0);
    return {
      profileId: env.data.profileId,
      region: env.data.region,
      hero: env.data.hero ? mapV4ItemToCard(env.data.hero) : null,
      sections: nonEmptySections,
      partialResults: Boolean(env.data.partialResults),
      providerWarnings: env.data.providerWarnings || []
    };
  }

  public search(query: string, page = 1): Promise<SearchResponse> {
    return this.request<SearchResponse>(
      "/api/v2/search?q=" + encodeURIComponent(query) + "&page=" + page
    );
  }

  public async searchV4(query: string, type = "", page = 1, region = "IN"): Promise<SearchResponse> {
    let url = "/api/v4/search?q=" + encodeURIComponent(query) + "&page=" + page + "&region=" + encodeURIComponent(region) + "&includeMetadata=true";
    if (type) url += "&type=" + encodeURIComponent(type);
    const env = await this.request<V4Envelope<V4SearchItemRaw[]>>(url);
    return {
      query: query,
      items: (env.data || []).map(mapV4ItemToCard),
      page: env.meta ? env.meta.page : page,
      hasMore: env.meta ? Boolean(env.meta.hasMore) : false
    };
  }

  public async browseV4(params: {
    type?: string;
    genre?: string;
    year?: string;
    providerId?: string;
    page?: number;
    region?: string;
  }): Promise<BrowseResponse> {
    const page = params.page && params.page > 0 ? params.page : 1;
    let url = "/api/v4/browse?page=" + page + "&region=" + encodeURIComponent(params.region || "IN");
    if (params.type) url += "&type=" + encodeURIComponent(params.type);
    if (params.genre) url += "&genre=" + encodeURIComponent(params.genre);
    if (params.year) url += "&year=" + encodeURIComponent(params.year);
    if (params.providerId) url += "&providerId=" + encodeURIComponent(params.providerId);
    const env = await this.request<V4Envelope<V4SearchItemRaw[]>>(url);
    return {
      items: (env.data || []).map(mapV4ItemToCard),
      page: env.meta ? env.meta.page : page,
      pageSize: env.meta ? env.meta.pageSize : 20,
      hasMore: env.meta ? Boolean(env.meta.hasMore) : false
    };
  }

  public async getLibraryV4(params?: {
    providerId?: string;
    type?: string;
    unwatchedOnly?: boolean;
  }): Promise<V4LibraryResponse> {
    const queryParts: string[] = [];
    if (params && params.providerId) queryParts.push("providerId=" + encodeURIComponent(params.providerId));
    if (params && params.type) queryParts.push("type=" + encodeURIComponent(params.type));
    if (params && params.unwatchedOnly) queryParts.push("unwatchedOnly=true");
    const url = "/api/v4/library" + (queryParts.length > 0 ? "?" + queryParts.join("&") : "");
    const env = await this.request<
      V4Envelope<{
        collections?: LibraryCollectionDto[];
        libraries?: LibraryCollectionDto[];
        items?: V4SearchItemRaw[];
      }>
    >(url);
    if (!env.data) {
      return { collections: [], items: [] };
    }
    return {
      collections: env.data.collections || env.data.libraries || [],
      items: (env.data.items || []).map(mapV4ItemToCard)
    };
  }

  public async syncLibraryV4(providerId?: string): Promise<LibrarySyncResultDto> {
    const url = "/api/v4/library/sync" + (providerId ? "?providerId=" + encodeURIComponent(providerId) : "");
    const env = await this.request<V4Envelope<LibrarySyncResultDto>>(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({})
    });
    return env.data || { syncedCount: 0, mappedCount: 0, durationMs: 0 };
  }

  public getTitleDetails(id: string, profileId = "default"): Promise<TitleDetailsResponse> {
    return this.request<TitleDetailsResponse>(
      "/api/v2/title/" + encodeURIComponent(id) + "?profileId=" + encodeURIComponent(profileId)
    );
  }

  public async getTitleDetailsV4(id: string, profileId = "default", region = "IN"): Promise<TitleDetailsResponse> {
    const env = await this.request<V4TitleDetailsRaw>(
      "/api/v4/titles/" + encodeURIComponent(id) + "?profileId=" + encodeURIComponent(profileId) + "&region=" + encodeURIComponent(region)
    );
    if (!env.data) throw new ApiError(404, env.error ? env.error.message : "Title not found");
    const d = env.data;
    const sources: V4TitleSourceDto[] = (d.sources || []).map((s) => ({
      providerId: s.providerId,
      providerName: s.providerName,
      providerItemId: s.providerItemId,
      assetType: s.assetType || "FEATURE_FILM",
      authorizationMode: s.authorizationMode,
      label: s.label || s.providerName,
      qualityLabel: s.qualityLabel || null,
      container: s.container || null,
      videoCodec: s.videoCodec || null,
      audioCodec: s.audioCodec || null,
      width: s.width || null,
      height: s.height || null,
      bitrateBps: s.bitrateBps || null,
      compatible: s.compatible !== false,
      reason: s.reason || null
    }));
    const firstSource = sources.length > 0 ? sources[0] : null;
    return {
      id: d.canonicalId,
      canonicalId: d.canonicalId,
      providerId: firstSource ? firstSource.providerId : "tmdb",
      mediaId: firstSource ? firstSource.providerItemId : d.canonicalId,
      title: d.title,
      mediaType: d.mediaType,
      year: d.year,
      plot: d.overview,
      tags: d.genres || [],
      genres: d.genres || [],
      durationMs: d.runtimeMs,
      posterArtworkUrl: d.posterArtworkUrl,
      backdropArtworkUrl: d.backdropArtworkUrl,
      inWatchlist: d.inWatchlist,
      resumePositionMs: d.resumePositionMs || 0,
      resumeEpisodeId: d.resumeEpisodeId,
      primaryAction: d.primaryAction,
      availabilityState: d.availabilityState,
      voteAverage: d.voteAverage,
      cast: d.cast || [],
      trailers: d.trailers || [],
      offers: d.offers || [],
      similar: (d.similar || []).map(mapV4ItemToCard),
      seasonNumbers: d.seasonNumbers || [],
      nextUpEpisode: d.nextUpEpisode
        ? {
            id: d.nextUpEpisode.id,
            mediaId: d.nextUpEpisode.providerItemId || d.nextUpEpisode.id,
            title: d.nextUpEpisode.name,
            season: d.nextUpEpisode.seasonNumber,
            episode: d.nextUpEpisode.episodeNumber,
            durationMs: d.nextUpEpisode.durationMs,
            posterArtworkUrl: d.nextUpEpisode.stillArtworkUrl,
            resumePositionMs: d.nextUpEpisode.resumePositionMs || 0,
            completed: Boolean(d.nextUpEpisode.completed),
            overview: d.nextUpEpisode.overview || null
          }
        : null,
      collectionId: d.collectionId || null,
      collectionName: d.collectionName || null,
      attribution: d.attribution,
      episodes: (d.episodes || []).map((ep) => ({
        id: ep.id,
        mediaId: ep.providerItemId || ep.id,
        title: ep.name,
        season: ep.seasonNumber,
        episode: ep.episodeNumber,
        durationMs: ep.durationMs,
        posterArtworkUrl: ep.stillArtworkUrl,
        resumePositionMs: ep.resumePositionMs || 0,
        completed: Boolean(ep.completed),
        overview: ep.overview || null
      })),
      providers: sources.map((s) => ({
        id: s.providerId,
        name: s.providerName,
        kind: s.authorizationMode
      })),
      sources: sources
    };
  }

  public async getTitleSeasonV4(
    canonicalId: string,
    seasonNumber: number,
    profileId = "default",
    region = "IN"
  ): Promise<EpisodeDto[]> {
    const env = await this.request<
      V4Envelope<{
        canonicalId: string;
        seasonNumber: number;
        episodes: Array<{
          id: string;
          seasonNumber: number;
          episodeNumber: number;
          name: string;
          overview?: string | null;
          stillArtworkUrl?: string | null;
          durationMs?: number | null;
          providerItemId?: string | null;
          resumePositionMs?: number;
          completed?: boolean;
        }>;
      }>
    >(
      "/api/v4/titles/" +
        encodeURIComponent(canonicalId) +
        "/seasons/" +
        encodeURIComponent(String(seasonNumber)) +
        "?profileId=" +
        encodeURIComponent(profileId) +
        "&region=" +
        encodeURIComponent(region)
    );
    const eps = env.data && env.data.episodes ? env.data.episodes : [];
    return eps.map((ep) => ({
      id: ep.id,
      mediaId: ep.providerItemId || ep.id,
      title: ep.name,
      season: ep.seasonNumber,
      episode: ep.episodeNumber,
      durationMs: ep.durationMs,
      posterArtworkUrl: ep.stillArtworkUrl,
      resumePositionMs: ep.resumePositionMs || 0,
      completed: Boolean(ep.completed),
      overview: ep.overview || null
    }));
  }

  public async searchPeopleV4(query: string): Promise<V4PersonResult[]> {
    const env = await this.request<V4Envelope<V4PersonResult[]>>(
      "/api/v4/people/search?q=" + encodeURIComponent(query)
    );
    return env.data || [];
  }

  public async getPersonDetailsV4(personId: number): Promise<V4PersonDetails | null> {
    const env = await this.request<
      V4Envelope<{
        personId: number;
        name: string;
        knownForDepartment?: string | null;
        biography?: string | null;
        birthday?: string | null;
        placeOfBirth?: string | null;
        profileArtworkUrl?: string | null;
        credits?: V4SearchItemRaw[];
      }>
    >("/api/v4/people/" + encodeURIComponent(String(personId)));
    if (!env.data) return null;
    return {
      personId: env.data.personId,
      name: env.data.name,
      knownForDepartment: env.data.knownForDepartment || null,
      biography: env.data.biography || null,
      birthday: env.data.birthday || null,
      placeOfBirth: env.data.placeOfBirth || null,
      profileArtworkUrl: env.data.profileArtworkUrl || null,
      credits: (env.data.credits || []).map(mapV4ItemToCard)
    };
  }

  public async getCollectionDetailsV4(collectionId: number): Promise<V4CollectionDetails | null> {
    const env = await this.request<
      V4Envelope<{
        collectionId: number;
        name: string;
        overview?: string | null;
        posterArtworkUrl?: string | null;
        backdropArtworkUrl?: string | null;
        parts?: V4SearchItemRaw[];
      }>
    >("/api/v4/collections/" + encodeURIComponent(String(collectionId)));
    if (!env.data) return null;
    return {
      collectionId: env.data.collectionId,
      name: env.data.name,
      overview: env.data.overview || null,
      posterArtworkUrl: env.data.posterArtworkUrl || null,
      backdropArtworkUrl: env.data.backdropArtworkUrl || null,
      parts: (env.data.parts || []).map(mapV4ItemToCard)
    };
  }

  public async getLiveChannelsV4(group?: string): Promise<V4LiveChannelsResponse> {
    const url =
      "/api/v4/live/channels" + (group ? "?group=" + encodeURIComponent(group) : "");
    const env = await this.request<V4Envelope<V4LiveChannelsResponse>>(url);
    return env.data || { groups: [], channels: [] };
  }

  public async getTitleSourcesV4(canonicalId: string): Promise<V4TitleSourceDto[]> {
    const env = await this.request<V4Envelope<V4TitleSourceRaw[]>>(
      "/api/v4/titles/" + encodeURIComponent(canonicalId) + "/sources"
    );
    return (env.data || []).map((s) => ({
      providerId: s.providerId,
      providerName: s.providerName,
      providerItemId: s.providerItemId,
      assetType: s.assetType || "FEATURE_FILM",
      authorizationMode: s.authorizationMode,
      label: s.label || s.providerName,
      qualityLabel: s.qualityLabel || null,
      container: s.container || null,
      videoCodec: s.videoCodec || null,
      audioCodec: s.audioCodec || null,
      width: s.width || null,
      height: s.height || null,
      bitrateBps: s.bitrateBps || null,
      compatible: s.compatible !== false,
      reason: s.reason || null
    }));
  }

  public resolvePlayback(req: PlaybackResolveRequest): Promise<PlaybackResolveResponse> {
    return this.request<PlaybackResolveResponse>("/api/v2/playback/resolve", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(req)
    });
  }

  public closePlayback(sessionToken: string): Promise<PlaybackCloseResponse> {
    return this.request<PlaybackCloseResponse>("/api/v2/playback/close", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ sessionToken: sessionToken })
    });
  }

  public fetchSubtitles(cueUrl: string): Promise<SubtitleCue[]> {
    return this.request<SubtitleCue[]>(cueUrl);
  }

  public reportProgress(req: HistoryProgressRequest): Promise<HistoryProgressResponse> {
    return this.request<HistoryProgressResponse>("/api/v2/history/progress", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(req)
    });
  }

  public async markWatchedV4(req: HistoryWatchedRequest): Promise<{ saved: boolean }> {
    const env = await this.request<V4Envelope<{ saved?: boolean }>>("/api/v4/history/watched", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(req)
    });
    return { saved: env.data ? Boolean(env.data.saved !== false) : true };
  }

  public async updateProfilePreferencesV4(
    profileId: string,
    req: ProfilePreferencesUpdateRequest
  ): Promise<ProfileDto> {
    const env = await this.request<V4Envelope<ProfileDto>>(
      "/api/v4/profiles/" + encodeURIComponent(profileId) + "/preferences",
      {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(req)
      }
    );
    if (env.data) return env.data;
    return {
      id: profileId,
      name: profileId,
      isKids: false,
      preferredLang: req.preferredLang,
      subtitleLang: req.subtitleLang,
      subtitleStyle: req.subtitleStyle
    };
  }

  public getWatchlist(profileId = "default"): Promise<WatchlistItemDto[]> {
    return this.request<WatchlistItemDto[]>(
      "/api/v2/watchlist?profileId=" + encodeURIComponent(profileId)
    );
  }

  public addToWatchlist(req: WatchlistAddRequest): Promise<{ saved: boolean }> {
    return this.request<{ saved: boolean }>("/api/v2/watchlist", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(req)
    });
  }

  public removeFromWatchlist(canonicalId: string, profileId = "default"): Promise<{ deleted: boolean }> {
    return this.request<{ deleted: boolean }>(
      "/api/v2/watchlist?profileId=" + encodeURIComponent(profileId) + "&canonicalId=" + encodeURIComponent(canonicalId),
      { method: "DELETE" }
    );
  }

  public sendTelemetry(req: TelemetryLogRequest): Promise<{ stored: boolean }> {
    return this.request<{ stored: boolean }>("/api/v2/telemetry/log", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(req)
    }).catch(() => ({ stored: false }));
  }
}

interface V4SearchItemRaw {
  canonicalId: string;
  mediaType: string;
  title: string;
  year?: number | null;
  posterArtworkUrl?: string | null;
  backdropArtworkUrl?: string | null;
  playbackSummary?: string | null;
  providerBadges?: Array<{ id: string; name: string; kind: string }>;
  resumePositionMs?: number | null;
  durationMs?: number | null;
  genres?: string[];
  availabilitySummary?: {
    primaryState?: string;
    playableInAppCount?: number;
  };
}

interface V4TitleSourceRaw {
  providerId: string;
  providerName: string;
  providerItemId: string;
  assetType?: string;
  authorizationMode: string;
  label?: string;
  qualityLabel?: string | null;
  container?: string | null;
  videoCodec?: string | null;
  audioCodec?: string | null;
  width?: number | null;
  height?: number | null;
  bitrateBps?: number | null;
  compatible?: boolean;
  reason?: string | null;
}

type V4TitleDetailsRaw = V4Envelope<{
  canonicalId: string;
  mediaType: string;
  title: string;
  year?: number | null;
  overview?: string | null;
  genres?: string[];
  runtimeMs?: number | null;
  voteAverage?: number | null;
  posterArtworkUrl?: string | null;
  backdropArtworkUrl?: string | null;
  inWatchlist: boolean;
  resumePositionMs?: number;
  resumeEpisodeId?: string | null;
  primaryAction?: string;
  availabilityState?: string;
  cast?: V4CastMember[];
  trailers?: V4TrailerItem[];
  offers?: V4OfferItem[];
  similar?: V4SearchItemRaw[];
  seasonNumbers?: number[];
  nextUpEpisode?: {
    id: string;
    seasonNumber: number;
    episodeNumber: number;
    name: string;
    overview?: string | null;
    stillArtworkUrl?: string | null;
    durationMs?: number | null;
    providerItemId?: string | null;
    resumePositionMs?: number;
    completed?: boolean;
  } | null;
  collectionId?: number | null;
  collectionName?: string | null;
  attribution?: string | null;
  episodes?: Array<{
    id: string;
    seasonNumber: number;
    episodeNumber: number;
    name: string;
    overview?: string | null;
    stillArtworkUrl?: string | null;
    durationMs?: number | null;
    providerItemId?: string | null;
    resumePositionMs?: number;
    completed?: boolean;
  }>;
  sources?: V4TitleSourceRaw[];
}>;

function mapV4ItemToCard(raw: V4SearchItemRaw): MediaCardDto {
  const firstBadge = raw.providerBadges && raw.providerBadges.length > 0 ? raw.providerBadges[0] : null;
  const primaryState = raw.availabilitySummary ? raw.availabilitySummary.primaryState : undefined;
  const isUnavailable =
    raw.playbackSummary === "UNAVAILABLE" ||
    primaryState === "UNSUPPORTED_ON_DEVICE" ||
    primaryState === "NO_CONFIRMED_OFFER";
  return {
    id: raw.canonicalId,
    canonicalId: raw.canonicalId,
    providerId: firstBadge ? firstBadge.id : "tmdb",
    mediaId: raw.canonicalId,
    title: raw.title,
    mediaType: raw.mediaType,
    year: raw.year,
    posterArtworkUrl: raw.posterArtworkUrl,
    backdropArtworkUrl: raw.backdropArtworkUrl,
    resumePositionMs: raw.resumePositionMs,
    durationMs: raw.durationMs,
    playbackSummary: raw.playbackSummary,
    providerNames: (raw.providerBadges || []).map((b) => b.name),
    genres: raw.genres || [],
    unavailable: isUnavailable
  };
}
