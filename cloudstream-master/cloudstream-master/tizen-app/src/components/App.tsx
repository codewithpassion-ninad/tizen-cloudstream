import { h } from "preact";
import { useCallback, useEffect, useRef, useState } from "preact/hooks";
import {
  ApiClient,
  detectInitialServerUrl,
  loadLocalPreferences,
  parseProfilePreferences,
  saveLocalPreferences,
  saveServerUrl
} from "../api/client";
import {
  EpisodeDto,
  HealthResponse,
  HomeResponse,
  PlaybackResolveExternalResponse,
  ProfileDto,
  ProfilePreferences,
  SourceSummaryDto,
  SubtitleAppearance,
  TitleDetailsResponse,
  V4LiveChannelDto,
  V4TitleSourceDto,
  WatchlistItemDto
} from "../api/types";
import {
  exitTizenApp,
  focusFirstInScope,
  getActiveFocusScope,
  moveSpatialFocus,
  registerTizenKeys
} from "../navigation/spatialNav";
import { PlayerController, PlayerSnapshot } from "../player/PlayerController";
import { BrowseView } from "./BrowseView";
import { DetailsView } from "./DetailsView";
import { HomeView } from "./HomeView";
import { LibraryView } from "./LibraryView";
import { PlayerDrawerKind, PlayerOverlay } from "./PlayerOverlay";
import { SearchView } from "./SearchView";
import { SettingsView } from "./SettingsView";
import { AppViewName, Sidebar } from "./Sidebar";
import { SourcePickerModal } from "./SourcePickerModal";
import { WatchlistView } from "./WatchlistView";

export interface NavHistoryEntry {
  view: AppViewName;
  canonicalId?: string;
}

const MAX_HISTORY_DEPTH = 20;

const INITIAL_SNAPSHOT: PlayerSnapshot = {
  open: false,
  state: "NONE",
  usingAvPlay: false,
  title: "",
  sourceLabel: "",
  currentMs: 0,
  durationMs: 0,
  buffering: false,
  audioTracks: [],
  allAudioTracks: [],
  activeAudioIndex: null,
  subtitles: [],
  activeSubtitleId: null,
  subtitleOffsetMs: 0,
  nextEpisode: null,
  errorMessage: null,
  errorDetails: []
};

export function App() {
  const apiClientRef = useRef<ApiClient>(new ApiClient(detectInitialServerUrl()));
  const videoElRef = useRef<HTMLVideoElement | null>(null);
  const playerControllerRef = useRef<PlayerController | null>(null);

  const [serverUrl, setServerUrl] = useState<string>(apiClientRef.current.getServerUrl());
  const [statusText, setStatusText] = useState<string>("Connecting...");
  const [statusOk, setStatusOk] = useState<boolean | null>(null);
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [activeProfile, setActiveProfile] = useState<ProfileDto | null>(null);
  const [profiles, setProfiles] = useState<ProfileDto[]>([]);
  const [preferences, setPreferences] = useState<ProfilePreferences>(() => loadLocalPreferences());

  const [view, setView] = useState<AppViewName>("home");
  const [historyStack, setHistoryStack] = useState<NavHistoryEntry[]>([]);

  const [homeData, setHomeData] = useState<HomeResponse | null>(null);
  const [homeLoading, setHomeLoading] = useState<boolean>(false);
  const [homeError, setHomeError] = useState<string | null>(null);

  const [watchlist, setWatchlist] = useState<WatchlistItemDto[]>([]);
  const [watchlistLoading, setWatchlistLoading] = useState<boolean>(false);
  const [watchlistError, setWatchlistError] = useState<string | null>(null);

  const [details, setDetails] = useState<TitleDetailsResponse | null>(null);
  const [detailsLoading, setDetailsLoading] = useState<boolean>(false);
  const [detailsError, setDetailsError] = useState<string | null>(null);
  const [liveChannelQueue, setLiveChannelQueue] = useState<V4LiveChannelDto[]>([]);
  const [activeLiveChannelIndex, setActiveLiveChannelIndex] = useState<number>(-1);
  const [sourcePickerDetails, setSourcePickerDetails] = useState<TitleDetailsResponse | null>(null);

  const [settingsMsg, setSettingsMsg] = useState<string>("");
  const [externalModal, setExternalModal] = useState<PlaybackResolveExternalResponse | null>(null);
  const [toastMsg, setToastMsg] = useState<string>("");
  const toastTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const [playerSnapshot, setPlayerSnapshot] = useState<PlayerSnapshot>(INITIAL_SNAPSHOT);
  const [hudVisible, setHudVisible] = useState<boolean>(true);
  const [playerDrawer, setPlayerDrawer] = useState<PlayerDrawerKind>(null);
  const hudTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const detailsReqSeqRef = useRef(0);
  const enableCommercialOffers = Boolean(
    health && health.featureFlags && health.featureFlags.enableCommercialOffers === true
  );
  const enableCommercialOffersRef = useRef(enableCommercialOffers);
  enableCommercialOffersRef.current = enableCommercialOffers;

  const detailsRef = useRef<TitleDetailsResponse | null>(details);
  detailsRef.current = details;

  const showToast = useCallback((msg: string) => {
    setToastMsg(msg);
    if (toastTimerRef.current !== null) {
      clearTimeout(toastTimerRef.current);
    }
    toastTimerRef.current = setTimeout(() => {
      setToastMsg("");
    }, 3200);
  }, []);

  const wakeHud = useCallback((playingNow?: boolean) => {
    setHudVisible(true);
    if (hudTimerRef.current !== null) {
      clearTimeout(hudTimerRef.current);
    }
    hudTimerRef.current = setTimeout(() => {
      const ctrl = playerControllerRef.current;
      const isPlaying =
        playingNow !== undefined
          ? playingNow
          : ctrl && ctrl.stateManager.getState() === "PLAYING";
      if (isPlaying) {
        setHudVisible(false);
      }
    }, 5000);
  }, []);

  if (!playerControllerRef.current) {
    playerControllerRef.current = new PlayerController({
      apiClient: apiClientRef.current,
      getVideoElement: () => {
        if (!videoElRef.current) {
          throw new Error("HTML5 video element not mounted");
        }
        return videoElRef.current;
      },
      callbacks: {
        onSnapshot: (snap) => {
          setPlayerSnapshot(snap);
        },
        onExternalAction: (ext) => {
          if (enableCommercialOffersRef.current) {
            setExternalModal(ext);
          } else {
            showToast("No compatible in-app stream found for this source.");
            const activeD =
              (playerControllerRef.current && playerControllerRef.current.getActiveDetails()) ||
              detailsRef.current;
            if (activeD) {
              setSourcePickerDetails(activeD);
            }
          }
        },
        onToast: showToast
      }
    });
  }

  const profileId = activeProfile ? activeProfile.id : "default";
  const preferredSubtitleLang = preferences.subtitleLang || "en";

  // Keep PlayerController synced with active profile preferences
  useEffect(() => {
    if (playerControllerRef.current) {
      playerControllerRef.current.setSubtitleAppearance(preferences.subtitle);
      playerControllerRef.current.setAutoplayNext(preferences.autoplayNext);
    }
  }, [preferences]);

  const loadHome = useCallback((profId: string, regionCode: string) => {
    setHomeLoading(true);
    setHomeError(null);
    return apiClientRef.current
      .getHomeV4(profId, regionCode)
      .then((data) => {
        setHomeData(data);
        setHomeLoading(false);
      })
      .catch((err) => {
        setHomeError(err instanceof Error ? err.message : String(err));
        setHomeLoading(false);
      });
  }, []);

  const loadWatchlist = useCallback((profId: string) => {
    setWatchlistLoading(true);
    setWatchlistError(null);
    return apiClientRef.current
      .getWatchlist(profId)
      .then((items) => {
        setWatchlist(items || []);
        setWatchlistLoading(false);
      })
      .catch((err) => {
        setWatchlistError(err instanceof Error ? err.message : String(err));
        setWatchlistLoading(false);
      });
  }, []);

  const fetchTitleDetails = useCallback((id: string, profId: string, regionCode: string) => {
    const seq = ++detailsReqSeqRef.current;
    setDetailsLoading(true);
    setDetailsError(null);
    apiClientRef.current
      .getTitleDetailsV4(id, profId, regionCode)
      .then((res) => {
        if (seq !== detailsReqSeqRef.current) return;
        setDetails(res);
        setDetailsLoading(false);
      })
      .catch((err) => {
        if (seq !== detailsReqSeqRef.current) return;
        setDetailsError(err instanceof Error ? err.message : String(err));
        setDetailsLoading(false);
      });
  }, []);

  const pushHistoryEntry = useCallback((entry: NavHistoryEntry) => {
    setHistoryStack((prev) => {
      const last = prev.length > 0 ? prev[prev.length - 1] : null;
      if (last && last.view === entry.view && last.canonicalId === entry.canonicalId) {
        return prev;
      }
      const next = prev.concat([entry]);
      if (next.length > MAX_HISTORY_DEPTH) {
        return next.slice(next.length - MAX_HISTORY_DEPTH);
      }
      return next;
    });
  }, []);

  const connectToServer = useCallback(
    (targetUrl?: string) => {
      if (targetUrl) {
        const clean = saveServerUrl(targetUrl);
        apiClientRef.current.setServerUrl(clean);
        setServerUrl(clean);
      }
      setStatusText("Connecting...");
      setStatusOk(null);

      return apiClientRef.current
        .getHealth()
        .then((healthRes) => {
          setHealth(healthRes);
          setStatusText("Connected (" + healthRes.providers.length + " providers)");
          setStatusOk(true);
          return apiClientRef.current.getProfiles().then((profRes) => {
            const selected =
              profRes.profiles.find((p) => p.id === profRes.activeProfileId) ||
              profRes.profiles[0] || {
                id: healthRes.defaultProfileId || "default",
                name: "Family",
                isKids: false,
                preferredLang: "en",
                subtitleLang: "en"
              };
            setProfiles(profRes.profiles || []);
            setActiveProfile(selected);
            const parsedPrefs = parseProfilePreferences(selected);
            setPreferences(parsedPrefs);
            saveLocalPreferences(parsedPrefs);
            return { profId: selected.id, region: parsedPrefs.region };
          });
        })
        .then(({ profId, region }) => {
          setSettingsMsg("Connected to " + apiClientRef.current.getServerUrl());
          return loadHome(profId, region);
        })
        .catch((err) => {
          const msg = err instanceof Error ? err.message : String(err);
          setStatusText("Offline: " + apiClientRef.current.getServerUrl());
          setStatusOk(false);
          setSettingsMsg("Connection failed: " + msg);
          showToast("Cannot reach server at " + apiClientRef.current.getServerUrl());
          throw err;
        });
    },
    [loadHome, showToast]
  );

  const navigateTo = useCallback(
    (next: AppViewName) => {
      setSourcePickerDetails(null);
      if (next === "home") {
        setHistoryStack([]);
      } else if (view !== next) {
        if (view === "details") {
          if (details && details.canonicalId) {
            pushHistoryEntry({ view: "details", canonicalId: details.canonicalId });
          }
        } else {
          pushHistoryEntry({ view: view });
        }
      }
      setView(next);
      if (next === "home") {
        loadHome(profileId, preferences.region);
      } else if (next === "watchlist") {
        loadWatchlist(profileId);
      }
    },
    [details, loadHome, loadWatchlist, preferences.region, profileId, pushHistoryEntry, view]
  );

  const openTitleDetails = useCallback(
    (id: string) => {
      setSourcePickerDetails(null);
      if (view === "details") {
        if (details && details.canonicalId && details.canonicalId !== id) {
          pushHistoryEntry({ view: "details", canonicalId: details.canonicalId });
        }
      } else {
        pushHistoryEntry({ view: view });
      }
      setView("details");
      fetchTitleDetails(id, profileId, preferences.region);
    },
    [details, fetchTitleDetails, preferences.region, profileId, pushHistoryEntry, view]
  );

  const popNavigationHistory = useCallback(() => {
    if (historyStack.length === 0) {
      if (view !== "home") {
        setView("home");
        loadHome(profileId, preferences.region);
        return true;
      }
      return false;
    }
    const prev = historyStack[historyStack.length - 1];
    setHistoryStack((stack) => stack.slice(0, stack.length - 1));
    if (prev.view === "details" && prev.canonicalId) {
      setView("details");
      fetchTitleDetails(prev.canonicalId, profileId, preferences.region);
    } else {
      setView(prev.view);
      if (prev.view === "home") {
        loadHome(profileId, preferences.region);
      } else if (prev.view === "watchlist") {
        loadWatchlist(profileId);
      }
    }
    return true;
  }, [fetchTitleDetails, historyStack, loadHome, loadWatchlist, preferences.region, profileId, view]);

  const handleSavePreferences = useCallback(
    (nextPrefs: ProfilePreferences, silent = false) => {
      saveLocalPreferences(nextPrefs);
      setPreferences(nextPrefs);
      if (playerControllerRef.current) {
        playerControllerRef.current.setSubtitleAppearance(nextPrefs.subtitle);
        playerControllerRef.current.setAutoplayNext(nextPrefs.autoplayNext);
      }
      const styleJson = JSON.stringify({
        region: nextPrefs.region,
        autoplayNext: nextPrefs.autoplayNext,
        fontSize: nextPrefs.subtitle.fontSize,
        color: nextPrefs.subtitle.color,
        background: nextPrefs.subtitle.background,
        defaultDelayMs: nextPrefs.subtitle.defaultDelayMs,
        subtitle: nextPrefs.subtitle
      });
      apiClientRef.current
        .updateProfilePreferencesV4(profileId, {
          preferredLang: nextPrefs.preferredLang,
          subtitleLang: nextPrefs.subtitleLang,
          region: nextPrefs.region,
          autoplayNext: nextPrefs.autoplayNext,
          subtitleStyle: styleJson
        })
        .then((updatedProfile) => {
          setActiveProfile(updatedProfile);
          if (!silent) {
            showToast("Preferences saved");
          }
        })
        .catch(() => {
          if (!silent) {
            showToast("Saved locally (server offline)");
          }
        });
    },
    [profileId, showToast]
  );

  const handlePlayHero = useCallback(
    (id: string) => {
      apiClientRef.current
        .getTitleDetailsV4(id, profileId, preferences.region)
        .then((res) => {
          setDetails(res);
          setPlayerDrawer(null);
          wakeHud(true);
          return playerControllerRef.current!.playTitle(res, profileId, preferredSubtitleLang);
        })
        .catch((err) => {
          showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
        });
    },
    [preferences.region, preferredSubtitleLang, profileId, showToast, wakeHud]
  );

  const handlePlayTitle = useCallback(
    (d: TitleDetailsResponse) => {
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current!.playTitle(d, profileId, preferredSubtitleLang).catch((err) => {
        showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
      });
    },
    [preferredSubtitleLang, profileId, showToast, wakeHud]
  );

  const handlePlayEpisode = useCallback(
    (d: TitleDetailsResponse, ep: EpisodeDto) => {
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current!
        .playEpisode(d, ep, profileId, preferredSubtitleLang)
        .catch((err) => {
          showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
        });
    },
    [preferredSubtitleLang, profileId, showToast, wakeHud]
  );

  const handleSelectSourceFromPicker = useCallback(
    (src: V4TitleSourceDto) => {
      const targetDetails = sourcePickerDetails;
      setSourcePickerDetails(null);
      if (!targetDetails) return;
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current!
        .playTitle(targetDetails, profileId, preferredSubtitleLang, {
          providerId: src.providerId,
          mediaId: src.providerItemId
        })
        .catch((err) => {
          showToast("Playback failed: " + (err instanceof Error ? err.message : String(err)));
        });
    },
    [preferredSubtitleLang, profileId, showToast, sourcePickerDetails, wakeHud]
  );

  const handleClosePlayer = useCallback(() => {
    setPlayerDrawer(null);
    const ctrl = playerControllerRef.current!;
    ctrl.stopAndClose(false).then(() => {
      loadHome(profileId, preferences.region);
      if (view === "details" && details) {
        fetchTitleDetails(details.canonicalId || details.id, profileId, preferences.region);
      }
    });
  }, [details, fetchTitleDetails, loadHome, preferences.region, profileId, view]);

  const handleChooseSourceFromError = useCallback(() => {
    const ctrl = playerControllerRef.current!;
    const activeD = ctrl.getActiveDetails() || details;
    setPlayerDrawer(null);
    ctrl.stopAndClose(false, true).then(() => {
      if (activeD) {
        setSourcePickerDetails(activeD);
      } else {
        showToast("No title details available for source selection.");
      }
    });
  }, [details, showToast]);

  const handleToggleWatchlist = useCallback(
    (d: TitleDetailsResponse) => {
      const nextState = !d.inWatchlist;
      const op = nextState
        ? apiClientRef.current.addToWatchlist({
            profileId: profileId,
            canonicalId: d.canonicalId,
            title: d.title,
            mediaType: d.mediaType,
            posterArtworkToken: d.posterArtworkToken || null
          })
        : apiClientRef.current.removeFromWatchlist(d.canonicalId, profileId);

      op.then(() => {
        setDetails({ ...d, inWatchlist: nextState });
        showToast(nextState ? "Added to My List" : "Removed from My List");
      }).catch((err) => {
        showToast("Watchlist error: " + (err instanceof Error ? err.message : String(err)));
      });
    },
    [profileId, showToast]
  );

  const handleToggleWatched = useCallback(
    (d: TitleDetailsResponse, completed: boolean) => {
      apiClientRef.current
        .markWatchedV4({
          profileId: profileId,
          canonicalId: d.canonicalId,
          completed: completed
        })
        .then(() => {
          const nextPos = completed ? d.durationMs || 1 : 0;
          setDetails((prev) =>
            prev && prev.canonicalId === d.canonicalId
              ? { ...prev, resumePositionMs: nextPos }
              : prev
          );
          showToast(completed ? "Marked as watched" : "Marked as unwatched");
        })
        .catch((err) => {
          showToast("Update failed: " + (err instanceof Error ? err.message : String(err)));
        });
    },
    [profileId, showToast]
  );

  const handleRemoveWatchlist = useCallback(
    (canonicalId: string) => {
      apiClientRef.current
        .removeFromWatchlist(canonicalId, profileId)
        .then(() => {
          setWatchlist((prev) => prev.filter((item) => item.canonicalId !== canonicalId));
          showToast("Removed from My List");
        })
        .catch((err) => {
          showToast("Remove failed: " + (err instanceof Error ? err.message : String(err)));
        });
    },
    [profileId, showToast]
  );

  const handleSelectAudioTrack = useCallback(
    (trackIndex: number) => {
      playerControllerRef.current!
        .selectAudioTrack(trackIndex)
        .then((ok) => {
          if (ok) {
            const track = playerSnapshot.audioTracks.find((t) => t.index === trackIndex);
            showToast("Audio: " + (track ? track.label : "Updated"));
          } else {
            showToast("Audio track switch unavailable mid-stream; active track unchanged.");
          }
        })
        .catch(() => {
          showToast("Failed to switch audio track");
        });
    },
    [playerSnapshot.audioTracks, showToast]
  );

  const handleCycleAudio = useCallback(() => {
    const tracks = playerSnapshot.audioTracks;
    if (tracks.length === 0) return;
    const currIdx = tracks.findIndex((t) => t.index === playerSnapshot.activeAudioIndex);
    const next = tracks[(currIdx + 1) % tracks.length];
    playerControllerRef.current!
      .selectAudioTrack(next.index)
      .then((ok) => {
        if (ok) {
          showToast("Audio: " + next.label);
        } else {
          showToast("Audio track switch unavailable mid-stream; active track unchanged.");
        }
      })
      .catch(() => {
        showToast("Failed to switch audio track");
      });
  }, [playerSnapshot.activeAudioIndex, playerSnapshot.audioTracks, showToast]);

  const handleSelectSubtitleTrack = useCallback(
    (trackId: string | null) => {
      playerControllerRef.current!
        .selectSubtitleTrack(trackId)
        .then(() => {
          if (!trackId) {
            showToast("Subtitles: Off");
          } else {
            const sub = playerSnapshot.subtitles.find((s) => s.trackId === trackId);
            showToast("Subtitles: " + (sub ? sub.label : "Updated"));
          }
        })
        .catch(() => {
          showToast("Failed to load subtitle track");
        });
    },
    [playerSnapshot.subtitles, showToast]
  );

  const handleCycleSubtitle = useCallback(() => {
    const subs = playerSnapshot.subtitles;
    if (subs.length === 0) return;
    if (!playerSnapshot.activeSubtitleId) {
      handleSelectSubtitleTrack(subs[0].trackId);
      return;
    }
    const idx = subs.findIndex((s) => s.trackId === playerSnapshot.activeSubtitleId);
    if (idx === -1 || idx === subs.length - 1) {
      handleSelectSubtitleTrack(null);
    } else {
      handleSelectSubtitleTrack(subs[idx + 1].trackId);
    }
  }, [handleSelectSubtitleTrack, playerSnapshot.activeSubtitleId, playerSnapshot.subtitles]);

  const handleAdjustSubOffset = useCallback(
    (deltaMs: number) => {
      let nextOffset = playerSnapshot.subtitleOffsetMs + deltaMs;
      if (nextOffset > 5000) nextOffset = -5000;
      if (nextOffset < -5000) nextOffset = 5000;
      playerControllerRef.current!.setSubtitleOffsetMs(nextOffset);
      showToast("Subtitle sync: " + (nextOffset >= 0 ? "+" : "") + nextOffset + "ms");
    },
    [playerSnapshot.subtitleOffsetMs, showToast]
  );

  const handleResetSubOffset = useCallback(() => {
    playerControllerRef.current!.resetSubtitleOffset();
    showToast("Subtitle sync reset");
  }, [showToast]);

  const handleUpdateSubtitleAppearance = useCallback(
    (appearance: SubtitleAppearance) => {
      handleSavePreferences(
        {
          ...preferences,
          subtitle: appearance
        },
        true
      );
    },
    [handleSavePreferences, preferences]
  );

  const handleSwitchSource = useCallback(
    (source: SourceSummaryDto) => {
      setPlayerDrawer(null);
      wakeHud(true);
      playerControllerRef.current!.switchSource(source).catch((err) => {
        showToast("Source switch failed: " + (err instanceof Error ? err.message : String(err)));
      });
    },
    [showToast, wakeHud]
  );

  const handleRetryPlayback = useCallback(() => {
    wakeHud(true);
    playerControllerRef.current!.retryPlayback().catch((err) => {
      showToast("Retry failed: " + (err instanceof Error ? err.message : String(err)));
    });
  }, [showToast, wakeHud]);

  const handlePlayNextEpisode = useCallback(() => {
    const ctrl = playerControllerRef.current!;
    const nextEp = ctrl.playbackQueue.advanceToNextEpisode();
    const activeD = ctrl.getActiveDetails() || details;
    if (nextEp && activeD) {
      handlePlayEpisode(activeD, nextEp);
    }
  }, [details, handlePlayEpisode]);

  useEffect(() => {
    registerTizenKeys();
    connectToServer()
      .then(() => {
        const firstNav = document.querySelector(".nav-btn") as HTMLElement | null;
        if (firstNav) firstNav.focus();
      })
      .catch(() => {
        setView("settings");
      });

    return () => {
      if (playerControllerRef.current) {
        playerControllerRef.current.dispose();
      }
      if (toastTimerRef.current !== null) clearTimeout(toastTimerRef.current);
      if (hudTimerRef.current !== null) clearTimeout(hudTimerRef.current);
    };
  }, []);

  // Deterministic focus placement on modal/drawer/player state transitions
  useEffect(() => {
    if (playerSnapshot.open) {
      if (playerSnapshot.errorMessage) {
        const retryBtn = document.getElementById("btn-error-retry");
        if (retryBtn) retryBtn.focus();
      } else if (playerDrawer !== null) {
        focusFirstInScope(document.getElementById("player-drawer"));
      } else {
        const playBtn = document.getElementById("btn-playpause");
        if (playBtn) playBtn.focus();
      }
    }
  }, [playerDrawer, playerSnapshot.errorMessage, playerSnapshot.open]);

  useEffect(() => {
    if (sourcePickerDetails) {
      focusFirstInScope(document.getElementById("source-picker-modal"));
    }
  }, [sourcePickerDetails]);

  useEffect(() => {
    if (externalModal) {
      focusFirstInScope(document.getElementById("external-modal"));
    }
  }, [externalModal]);

  useEffect(() => {
    // TV Back key (10009 / Escape) strictly pops:
    // Player Drawer -> Player -> SourcePickerModal/ExternalModal -> Details Stack -> Previous Tab -> Home -> Exit
    function handleBackAction() {
      if (playerSnapshot.open) {
        if (playerDrawer !== null) {
          setPlayerDrawer(null);
          return;
        }
        handleClosePlayer();
        return;
      }
      if (sourcePickerDetails) {
        setSourcePickerDetails(null);
        const btn = document.getElementById("btn-choose-source");
        if (btn) btn.focus();
        return;
      }
      if (externalModal) {
        setExternalModal(null);
        return;
      }
      if (popNavigationHistory()) {
        return;
      }
      exitTizenApp();
    }

    function onKeyDown(e: KeyboardEvent) {
      const code = e.keyCode;
      const key = e.key;

      if (playerSnapshot.open) {
        wakeHud();
      }

      const active = document.activeElement as HTMLElement | null;
      const inInput = active && (active.tagName === "INPUT" || active.tagName === "TEXTAREA");
      if (inInput && (key === "ArrowLeft" || code === 37 || key === "ArrowRight" || code === 39)) {
        return;
      }

      if (code === 10009 || key === "Escape") {
        e.preventDefault();
        handleBackAction();
        return;
      }

      const scope = getActiveFocusScope({
        playerOpen: playerSnapshot.open,
        playerDrawerOpen: playerDrawer !== null,
        sourcePickerOpen: Boolean(sourcePickerDetails),
        externalModalOpen: Boolean(externalModal)
      });

      if (key === "ArrowLeft" || code === 37) {
        e.preventDefault();
        moveSpatialFocus("left", scope);
      } else if (key === "ArrowRight" || code === 39) {
        e.preventDefault();
        moveSpatialFocus("right", scope);
      } else if (key === "ArrowUp" || code === 38) {
        e.preventDefault();
        moveSpatialFocus("up", scope);
      } else if (key === "ArrowDown" || code === 40) {
        e.preventDefault();
        moveSpatialFocus("down", scope);
      } else if (code === 10252) {
        if (playerSnapshot.open) playerControllerRef.current!.togglePlayPause();
      } else if (code === 415) {
        if (playerSnapshot.open) playerControllerRef.current!.play();
      } else if (code === 19) {
        if (playerSnapshot.open) playerControllerRef.current!.pause();
      } else if (code === 413) {
        if (playerSnapshot.open) handleClosePlayer();
      } else if (code === 417) {
        if (playerSnapshot.open) playerControllerRef.current!.seekRelative(15000);
      } else if (code === 412) {
        if (playerSnapshot.open) playerControllerRef.current!.seekRelative(-15000);
      } else if (code === 405 && playerSnapshot.open) {
        handleCycleSubtitle();
      } else if (code === 404 && playerSnapshot.open) {
        handleCycleAudio();
      }
    }

    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [
    externalModal,
    handleClosePlayer,
    handleCycleAudio,
    handleCycleSubtitle,
    playerDrawer,
    playerSnapshot.open,
    popNavigationHistory,
    sourcePickerDetails,
    wakeHud
  ]);

  const handleBindVideoRef = useCallback((el: HTMLVideoElement | null) => {
    videoElRef.current = el;
  }, []);

  const handleBindSubtitleRef = useCallback((el: HTMLDivElement | null) => {
    if (playerControllerRef.current) {
      playerControllerRef.current.setSubtitleOverlayTarget(el);
    }
  }, []);

  let sidebarPrevView: AppViewName = "home";
  for (let i = historyStack.length - 1; i >= 0; i--) {
    if (historyStack[i].view !== "details") {
      sidebarPrevView = historyStack[i].view;
      break;
    }
  }

  return (
    <div id="app">
      <Sidebar
        activeView={view}
        prevView={sidebarPrevView}
        statusText={statusText}
        statusOk={statusOk}
        activeProfile={activeProfile}
        health={health}
        onNavigate={navigateTo}
      />

      <main id="main-view">
        {view === "home" ? (
          <HomeView
            apiClient={apiClientRef.current}
            homeData={homeData}
            loading={homeLoading}
            error={homeError}
            onSelectTitle={openTitleDetails}
            onPlayHero={handlePlayHero}
            onRefresh={() => loadHome(profileId, preferences.region)}
            onOpenSettings={() => navigateTo("settings")}
          />
        ) : null}

        {view === "movies" ? (
          <BrowseView
            apiClient={apiClientRef.current}
            mediaType="MOVIE"
            title="Movies"
            region={preferences.region}
            health={health}
            onSelectTitle={openTitleDetails}
            onOpenSettings={() => navigateTo("settings")}
          />
        ) : null}

        {view === "series" ? (
          <BrowseView
            apiClient={apiClientRef.current}
            mediaType="SERIES"
            title="Series"
            region={preferences.region}
            health={health}
            onSelectTitle={openTitleDetails}
            onOpenSettings={() => navigateTo("settings")}
          />
        ) : null}

        {view === "anime" ? (
          <BrowseView
            apiClient={apiClientRef.current}
            mediaType="ANIME"
            title="Anime"
            region={preferences.region}
            health={health}
            onSelectTitle={openTitleDetails}
            onOpenSettings={() => navigateTo("settings")}
          />
        ) : null}

        {view === "live" ? (
          <BrowseView
            apiClient={apiClientRef.current}
            mediaType="LIVE"
            title="Live"
            region={preferences.region}
            health={health}
            onSelectTitle={openTitleDetails}
            onPlayLiveChannel={(channel, allChannels) => {
              const idx = allChannels.findIndex((c) => c.canonicalId === channel.canonicalId);
              setLiveChannelQueue(allChannels);
              setActiveLiveChannelIndex(idx >= 0 ? idx : 0);
              if (playerControllerRef.current) {
                playerControllerRef.current
                  .playTitle({
                    id: channel.canonicalId,
                    canonicalId: channel.canonicalId,
                    providerId: channel.providerId,
                    mediaId: channel.id,
                    title: channel.name + (channel.nowPlaying ? " — " + channel.nowPlaying.title : ""),
                    mediaType: "LIVE",
                    tags: [channel.group],
                    inWatchlist: false,
                    resumePositionMs: 0,
                    episodes: [],
                    providers: []
                  })
                  .catch((err) => showToast(err instanceof Error ? err.message : String(err)));
              }
            }}
            onOpenSettings={() => navigateTo("settings")}
          />
        ) : null}

        {view === "library" ? (
          <LibraryView
            apiClient={apiClientRef.current}
            onSelectTitle={openTitleDetails}
            onOpenSettings={() => navigateTo("settings")}
            onToast={showToast}
          />
        ) : null}

        {view === "search" ? (
          <SearchView
            apiClient={apiClientRef.current}
            region={preferences.region}
            onSelectTitle={openTitleDetails}
          />
        ) : null}

        {view === "watchlist" ? (
          <WatchlistView
            apiClient={apiClientRef.current}
            items={watchlist}
            loading={watchlistLoading}
            error={watchlistError}
            onSelectTitle={openTitleDetails}
            onRemove={handleRemoveWatchlist}
            onRefresh={() => loadWatchlist(profileId)}
            onExplore={() => navigateTo("home")}
          />
        ) : null}

        {view === "settings" ? (
          <SettingsView
            serverUrl={serverUrl}
            health={health}
            activeProfile={activeProfile}
            profiles={profiles}
            preferences={preferences}
            testMessage={settingsMsg}
            onSwitchProfile={(nextProf) => {
              setActiveProfile(nextProf);
              const parsed = parseProfilePreferences(nextProf);
              setPreferences(parsed);
              saveLocalPreferences(parsed);
              loadHome(nextProf.id, parsed.region);
              loadWatchlist(nextProf.id);
              showToast("Switched profile to " + nextProf.name);
            }}
            onSaveServerUrl={(url) => {
              connectToServer(url)
                .then(() => showToast("Connected!"))
                .catch(() => undefined);
            }}
            onSavePreferences={(nextPrefs) => handleSavePreferences(nextPrefs, false)}
          />
        ) : null}

        {view === "details" ? (
          <DetailsView
            apiClient={apiClientRef.current}
            details={details}
            loading={detailsLoading}
            error={detailsError}
            onPlayTitle={handlePlayTitle}
            onPlayEpisode={handlePlayEpisode}
            onOpenSourcePicker={(d) => setSourcePickerDetails(d)}
            onToggleWatchlist={handleToggleWatchlist}
            onToggleWatched={handleToggleWatched}
            onSelectTitle={openTitleDetails}
            onBack={popNavigationHistory}
            onToast={showToast}
          />
        ) : null}
      </main>

      {sourcePickerDetails ? (
        <SourcePickerModal
          apiClient={apiClientRef.current}
          details={sourcePickerDetails}
          onSelectSource={handleSelectSourceFromPicker}
          onClose={() => {
            setSourcePickerDetails(null);
            const btn = document.getElementById("btn-choose-source");
            if (btn) btn.focus();
          }}
        />
      ) : null}

      {enableCommercialOffers && externalModal ? (
        <div id="external-modal" class="modal" role="dialog" aria-modal="true" aria-label="External Playback">
          <div class="modal-box">
            <h2>External Playback Required</h2>
            <p class="muted" style={{ marginTop: "12px" }}>
              {externalModal.externalActionLabel}
              {externalModal.externalAppId ? " (App ID: " + externalModal.externalAppId + ")" : ""}
            </p>
            <button
              type="button"
              class="focusable primary-btn"
              onClick={() => setExternalModal(null)}
            >
              Close
            </button>
          </div>
        </div>
      ) : null}

      <PlayerOverlay
        snapshot={playerSnapshot}
        hudVisible={hudVisible}
        activeDrawer={playerDrawer}
        onSetDrawer={(d) => {
          setPlayerDrawer(d);
          wakeHud();
        }}
        onTogglePlayPause={() => playerControllerRef.current!.togglePlayPause()}
        onSeekRelative={(delta) => playerControllerRef.current!.seekRelative(delta)}
        onSelectAudioTrack={handleSelectAudioTrack}
        onSelectSubtitleTrack={handleSelectSubtitleTrack}
        onAdjustSubtitleOffset={handleAdjustSubOffset}
        onResetSubtitleOffset={handleResetSubOffset}
        onUpdateSubtitleAppearance={handleUpdateSubtitleAppearance}
        onSwitchSource={handleSwitchSource}
        onRetryPlayback={handleRetryPlayback}
        onChooseSourceFromError={handleChooseSourceFromError}
        onPlayNextEpisode={handlePlayNextEpisode}
        onZapChannel={
          liveChannelQueue.length > 1 && activeLiveChannelIndex >= 0
            ? (delta) => {
                const len = liveChannelQueue.length;
                const nextIdx = (activeLiveChannelIndex + delta + len) % len;
                const nextCh = liveChannelQueue[nextIdx];
                setActiveLiveChannelIndex(nextIdx);
                if (playerControllerRef.current && nextCh) {
                  playerControllerRef.current
                    .playTitle({
                      id: nextCh.canonicalId,
                      canonicalId: nextCh.canonicalId,
                      providerId: nextCh.providerId,
                      mediaId: nextCh.id,
                      title: nextCh.name + (nextCh.nowPlaying ? " — " + nextCh.nowPlaying.title : ""),
                      mediaType: "LIVE",
                      tags: [nextCh.group],
                      inWatchlist: false,
                      resumePositionMs: 0,
                      episodes: [],
                      providers: []
                    })
                    .catch((err) => showToast(err instanceof Error ? err.message : String(err)));
                }
              }
            : undefined
        }
        onClose={() => {
          setLiveChannelQueue([]);
          setActiveLiveChannelIndex(-1);
          handleClosePlayer();
        }}
        onUserActivity={() => wakeHud()}
        onBindVideoRef={handleBindVideoRef}
        onBindSubtitleRef={handleBindSubtitleRef}
      />

      <div id="toast" class={"toast" + (toastMsg ? "" : " hidden")}>
        {toastMsg}
      </div>
    </div>
  );
}
