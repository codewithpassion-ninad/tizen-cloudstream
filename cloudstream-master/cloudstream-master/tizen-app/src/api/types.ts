export interface ErrorResponse {
  error: string;
  code?: string | null;
  details?: string[];
}

export interface ProviderRuntimeStatus {
  id: string;
  name: string;
  kind: string;
  enabled: boolean;
  healthStatus: string;
  failureCount: number;
  lastError?: string | null;
  capabilities?: string[];
}

export interface HealthResponse {
  status: string;
  version: string;
  dbMigrationVersion: number;
  defaultProfileId: string;
  providers: ProviderRuntimeStatus[];
  featureFlags?: Record<string, boolean>;
}

export interface V4ProviderWarning {
  providerId: string;
  status: string;
  message: string;
}

export interface MediaCardDto {
  id: string;
  canonicalId: string;
  providerId: string;
  mediaId: string;
  title: string;
  mediaType: string;
  year?: number | null;
  posterArtworkToken?: string | null;
  posterArtworkUrl?: string | null;
  backdropArtworkToken?: string | null;
  backdropArtworkUrl?: string | null;
  resumePositionMs?: number | null;
  durationMs?: number | null;
  playbackSummary?: string | null;
  providerNames?: string[];
  genres?: string[];
  unavailable?: boolean;
}

export interface HomeSectionDto {
  id: string;
  title: string;
  kind: string;
  items: MediaCardDto[];
}

export interface HomeResponse {
  profileId: string;
  region?: string;
  hero?: MediaCardDto | null;
  sections: HomeSectionDto[];
  partialResults?: boolean;
  providerWarnings?: V4ProviderWarning[];
}

export interface SearchResponse {
  query: string;
  items: MediaCardDto[];
  page?: number;
  hasMore?: boolean;
}

export interface BrowseResponse {
  items: MediaCardDto[];
  page: number;
  pageSize: number;
  hasMore: boolean;
}

export interface LibraryCollectionDto {
  id: string;
  name: string;
  collectionType: string;
  providerId: string;
  itemCount?: number | null;
}

export interface V4LibraryResponse {
  collections: LibraryCollectionDto[];
  items: MediaCardDto[];
}

export interface LibrarySyncResultDto {
  syncedCount: number;
  mappedCount: number;
  durationMs: number;
}

export interface V4TitleSourceDto {
  providerId: string;
  providerName: string;
  providerItemId: string;
  assetType: string;
  authorizationMode: string;
  label: string;
  qualityLabel?: string | null;
  container?: string | null;
  videoCodec?: string | null;
  audioCodec?: string | null;
  width?: number | null;
  height?: number | null;
  bitrateBps?: number | null;
  metadataConfidence?: string | null;
  compatible?: boolean;
  reason?: string | null;
}

export interface EpisodeDto {
  id: string;
  mediaId: string;
  title: string;
  season?: number | null;
  episode?: number | null;
  durationMs?: number | null;
  posterArtworkToken?: string | null;
  posterArtworkUrl?: string | null;
  resumePositionMs: number;
  completed?: boolean;
  overview?: string | null;
}

export interface TitleProviderDto {
  id: string;
  name: string;
  kind: string;
}

export interface TitleDetailsResponse {
  id: string;
  canonicalId: string;
  providerId: string;
  mediaId: string;
  title: string;
  mediaType: string;
  year?: number | null;
  plot?: string | null;
  tags: string[];
  durationMs?: number | null;
  posterArtworkToken?: string | null;
  posterArtworkUrl?: string | null;
  backdropArtworkToken?: string | null;
  backdropArtworkUrl?: string | null;
  inWatchlist: boolean;
  resumePositionMs: number;
  resumeEpisodeId?: string | null;
  episodes: EpisodeDto[];
  providers: TitleProviderDto[];
  sources?: V4TitleSourceDto[];
  primaryAction?: string | null;
  availabilityState?: string | null;
  genres?: string[];
  voteAverage?: number | null;
  cast?: V4CastMember[];
  trailers?: V4TrailerItem[];
  offers?: V4OfferItem[];
  similar?: MediaCardDto[];
  seasonNumbers?: number[];
  nextUpEpisode?: EpisodeDto | null;
  collectionId?: number | null;
  collectionName?: string | null;
  attribution?: string | null;
}

export interface V4PersonResult {
  personId: number;
  name: string;
  knownForDepartment?: string | null;
  profileArtworkUrl?: string | null;
  knownForTitles: string[];
}

export interface V4PersonDetails {
  personId: number;
  name: string;
  knownForDepartment?: string | null;
  biography?: string | null;
  birthday?: string | null;
  placeOfBirth?: string | null;
  profileArtworkUrl?: string | null;
  credits: MediaCardDto[];
}

export interface V4CollectionDetails {
  collectionId: number;
  name: string;
  overview?: string | null;
  posterArtworkUrl?: string | null;
  backdropArtworkUrl?: string | null;
  parts: MediaCardDto[];
}

export interface V4LiveEpgProgramDto {
  title: string;
  description?: string | null;
  startMs: number;
  stopMs: number;
}

export interface V4LiveChannelDto {
  id: string;
  canonicalId: string;
  providerId: string;
  name: string;
  group: string;
  logoUrl?: string | null;
  nowPlaying?: V4LiveEpgProgramDto | null;
  upNext?: V4LiveEpgProgramDto | null;
}

export interface V4LiveChannelsResponse {
  groups: string[];
  channels: V4LiveChannelDto[];
}

export interface V4CastMember {
  name: string;
  character?: string | null;
  profileArtworkUrl?: string | null;
}

export interface V4TrailerItem {
  id: string;
  name: string;
  assetType: string;
  site: string;
  key: string;
  externalUrl: string;
}

export interface V4OfferItem {
  id: string;
  offerType: string;
  serviceName: string;
  serviceLogoUrl?: string | null;
  webUrl?: string | null;
  deeplinkUrl?: string | null;
  priceAmount?: number | null;
  currency?: string | null;
  qualityLabel?: string | null;
  regionCode: string;
  checkedAt: number;
  expiresAt: number;
  sourceAttribution: string;
}

export interface V4Envelope<T> {
  data: T | null;
  meta: {
    requestId: string;
    page: number;
    pageSize: number;
    hasMore: boolean;
  };
  error?: { code: string; message: string; retryable: boolean } | null;
}

export interface SourceSummaryDto {
  sourceId: string;
  providerId: string;
  label: string;
  container: string;
  videoCodec?: string | null;
  audioCodec?: string | null;
  width?: number | null;
  height?: number | null;
  bitrateBps?: number | null;
  metadataConfidence?: string | null;
}

export interface AudioTrackDto {
  trackId: string;
  lang: string;
  label: string;
  codec?: string | null;
  supported: boolean;
}

export interface SubtitleTrackDto {
  trackId: string;
  lang: string;
  label: string;
  format: string;
  cueUrl: string;
}

export interface PlaybackResolveRequest {
  providerId?: string | null;
  mediaId: string;
  canonicalId?: string | null;
  episodeId?: string | null;
  profileId?: string | null;
  lang?: string | null;
  sourceId?: string | null;
  maxWidth: number;
  maxHeight: number;
  maxBitrateBps: number;
  supportedCodecs: string[];
}

export interface PlaybackResolveOkResponse {
  status: "OK";
  sessionToken: string;
  expiresAtEpochMs: number;
  streamUrl: string;
  container: string;
  mimeType: string;
  selectedSource: SourceSummaryDto;
  alternativeSources: SourceSummaryDto[];
  audioTracks: AudioTrackDto[];
  subtitles: SubtitleTrackDto[];
  resumePositionMs: number;
}

export interface PlaybackResolveExternalResponse {
  status: "EXTERNAL_APP_ONLY";
  externalActionLabel: string;
  externalAppId?: string | null;
}

export type PlaybackResolveResponse =
  | PlaybackResolveOkResponse
  | PlaybackResolveExternalResponse;

export interface PlaybackCloseRequest {
  sessionToken: string;
}

export interface PlaybackCloseResponse {
  closed: boolean;
}

export interface SubtitleCue {
  startMs: number;
  endMs: number;
  text: string;
}

export interface ProfileDto {
  id: string;
  name: string;
  isKids: boolean;
  preferredLang: string;
  subtitleLang?: string | null;
  subtitleStyle?: string | null;
}

export interface ProfilesResponse {
  activeProfileId: string;
  profiles: ProfileDto[];
}

export interface HistoryProgressRequest {
  profileId?: string;
  canonicalId: string;
  providerId: string;
  mediaId: string;
  episodeId?: string | null;
  title: string;
  posterArtworkToken?: string | null;
  positionMs: number;
  durationMs: number;
  completed?: boolean;
}

export interface HistoryProgressResponse {
  saved: boolean;
  itemKey: string;
}

export interface WatchlistItemDto {
  profileId: string;
  canonicalId: string;
  title: string;
  mediaType: string;
  posterArtworkToken?: string | null;
  posterArtworkUrl?: string | null;
  addedAt: number;
}

export interface WatchlistAddRequest {
  profileId?: string;
  canonicalId: string;
  title: string;
  mediaType: string;
  posterArtworkToken?: string | null;
}

export type SubtitleFontSize = "small" | "medium" | "large";
export type SubtitleBackgroundMode = "none" | "translucent" | "solid";

export interface SubtitleAppearance {
  fontSize: SubtitleFontSize;
  color: string;
  background: SubtitleBackgroundMode;
  defaultDelayMs: number;
}

export interface ProfilePreferences {
  region: string;
  preferredLang: string;
  subtitleLang: string;
  autoplayNext: boolean;
  subtitle: SubtitleAppearance;
}

export interface ProfilePreferencesUpdateRequest {
  preferredLang: string;
  subtitleLang: string;
  region: string;
  autoplayNext: boolean;
  subtitleStyle: string;
}

export interface HistoryWatchedRequest {
  profileId?: string;
  canonicalId: string;
  episodeId?: string | null;
  completed: boolean;
}

export interface TelemetryLogRequest {
  deviceId?: string;
  level: string;
  component: string;
  message: string;
  contextJson?: string;
}
