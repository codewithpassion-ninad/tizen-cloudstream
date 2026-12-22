import { EpisodeDto, SourceSummaryDto } from "../api/types";

export class PlaybackQueue {
  private episodes: EpisodeDto[] = [];
  private currentEpisodeIndex = -1;
  private sources: SourceSummaryDto[] = [];
  private failedSourceIds: Record<string, boolean> = {};

  public setEpisodes(episodes: EpisodeDto[], currentEpisodeId?: string | null): void {
    this.episodes = (episodes || []).slice();
    if (currentEpisodeId) {
      this.currentEpisodeIndex = this.episodes.findIndex(
        (ep) => ep.id === currentEpisodeId || ep.mediaId === currentEpisodeId
      );
    } else {
      this.currentEpisodeIndex = -1;
    }
  }

  public getCurrentEpisode(): EpisodeDto | null {
    if (this.currentEpisodeIndex < 0 || this.currentEpisodeIndex >= this.episodes.length) {
      return null;
    }
    return this.episodes[this.currentEpisodeIndex];
  }

  public getNextEpisode(): EpisodeDto | null {
    const nextIdx = this.currentEpisodeIndex + 1;
    if (this.currentEpisodeIndex < 0 || nextIdx >= this.episodes.length) {
      return null;
    }
    return this.episodes[nextIdx];
  }

  public advanceToNextEpisode(): EpisodeDto | null {
    const next = this.getNextEpisode();
    if (next) {
      this.currentEpisodeIndex += 1;
    }
    return next;
  }

  public setSources(selected: SourceSummaryDto, alternatives: SourceSummaryDto[]): void {
    this.sources = [selected].concat(alternatives || []);
    this.failedSourceIds = {};
  }

  public markSourceFailed(sourceId: string): void {
    this.failedSourceIds[sourceId] = true;
  }

  public getNextAvailableSource(): SourceSummaryDto | null {
    for (let i = 0; i < this.sources.length; i++) {
      const s = this.sources[i];
      if (!this.failedSourceIds[s.sourceId]) {
        return s;
      }
    }
    return null;
  }

  public clear(): void {
    this.episodes = [];
    this.currentEpisodeIndex = -1;
    this.sources = [];
    this.failedSourceIds = {};
  }
}
