import { h } from "preact";
import { useCallback, useEffect, useState } from "preact/hooks";
import { ApiClient } from "../api/client";
import { LibraryCollectionDto, MediaCardDto } from "../api/types";
import { Icon } from "./Icons";
import { MediaCard } from "./MediaCard";

interface LibraryViewProps {
  apiClient: ApiClient;
  onSelectTitle: (id: string) => void;
  onOpenSettings: () => void;
  onToast: (msg: string) => void;
}

export function LibraryView(props: LibraryViewProps) {
  const { apiClient, onSelectTitle, onOpenSettings, onToast } = props;
  const [collections, setCollections] = useState<LibraryCollectionDto[]>([]);
  const [items, setItems] = useState<MediaCardDto[]>([]);
  const [selectedLibrary, setSelectedLibrary] = useState("");
  const [typeFilter, setTypeFilter] = useState("");
  const [unwatchedOnly, setUnwatchedOnly] = useState(false);
  const [loading, setLoading] = useState(false);
  const [syncing, setSyncing] = useState(false);
  const [syncSummary, setSyncSummary] = useState("");
  const [error, setError] = useState<string | null>(null);

  const loadLibrary = useCallback(
    (provFilter: string, tFilter: string, unwatched: boolean) => {
      setLoading(true);
      setError(null);
      apiClient
        .getLibraryV4({
          providerId: provFilter || undefined,
          type: tFilter || undefined,
          unwatchedOnly: unwatched
        })
        .then((res) => {
          setCollections(res.collections || []);
          setItems(res.items || []);
          setLoading(false);
        })
        .catch((err) => {
          setError(err instanceof Error ? err.message : String(err));
          setLoading(false);
        });
    },
    [apiClient]
  );

  useEffect(() => {
    loadLibrary("", "", false);
  }, [loadLibrary]);

  function handleSyncNow() {
    setSyncing(true);
    setSyncSummary("");
    apiClient
      .syncLibraryV4()
      .then((res) => {
        const msg =
          "Synced " +
          res.syncedCount +
          " items (" +
          res.mappedCount +
          " matched) in " +
          res.durationMs +
          "ms";
        setSyncSummary(msg);
        onToast("Library sync complete");
        setSyncing(false);
        loadLibrary(selectedLibrary, typeFilter, unwatchedOnly);
      })
      .catch((err) => {
        const msg = err instanceof Error ? err.message : String(err);
        onToast("Sync failed: " + msg);
        setSyncing(false);
      });
  }

  return (
    <section id="view-library" class="view active">
      <header class="view-header">
        <div class="header-row">
          <div>
            <h1>Personal Library</h1>
            {syncSummary ? <div class="muted">{syncSummary}</div> : null}
          </div>
          <button
            id="btn-library-sync"
            type="button"
            class="focusable primary-btn"
            disabled={syncing}
            onClick={handleSyncNow}
          >
            {syncing ? "Syncing..." : "Sync Now"}
          </button>
        </div>

        <div class="filter-bar">
          {collections.length > 0 ? (
            <div class="chip-row" aria-label="Libraries">
              <button
                type="button"
                class={"focusable chip-btn" + (selectedLibrary === "" ? " selected" : "")}
                onClick={() => {
                  setSelectedLibrary("");
                  loadLibrary("", typeFilter, unwatchedOnly);
                }}
              >
                All Libraries
              </button>
              {collections.map((col) => (
                <button
                  key={col.id}
                  type="button"
                  class={"focusable chip-btn" + (selectedLibrary === col.providerId ? " selected" : "")}
                  onClick={() => {
                    const nextProv = col.providerId || "";
                    setSelectedLibrary(nextProv);
                    loadLibrary(nextProv, typeFilter, unwatchedOnly);
                  }}
                >
                  {col.name}
                  {col.itemCount != null ? " (" + col.itemCount + ")" : ""}
                </button>
              ))}
            </div>
          ) : null}

          <div class="chip-row" aria-label="Library filters">
            {[
              { label: "All Types", value: "" },
              { label: "Movies", value: "MOVIE" },
              { label: "Series", value: "SERIES" }
            ].map((t) => (
              <button
                key={t.label}
                type="button"
                class={"focusable chip-btn" + (typeFilter === t.value ? " selected" : "")}
                onClick={() => {
                  setTypeFilter(t.value);
                  loadLibrary(selectedLibrary, t.value, unwatchedOnly);
                }}
              >
                {t.label}
              </button>
            ))}
            <button
              type="button"
              class={"focusable chip-btn" + (unwatchedOnly ? " selected" : "")}
              onClick={() => {
                const next = !unwatchedOnly;
                setUnwatchedOnly(next);
                loadLibrary(selectedLibrary, typeFilter, next);
              }}
            >
              {unwatchedOnly ? "Unwatched Only ✓" : "Unwatched Only"}
            </button>
          </div>
        </div>
      </header>

      <div id="library-results" class="scroll-area">
        {error ? (
          <div class="status-banner error-banner" role="alert">
            <div class="status-banner-body">
              <strong>Failed to load personal library</strong>
              <p class="muted">{error}</p>
            </div>
            <div class="status-banner-actions">
              <button
                type="button"
                class="focusable primary-btn"
                onClick={() => loadLibrary(selectedLibrary, typeFilter, unwatchedOnly)}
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
              <Icon name="server" size={38} />
            </div>
            <h3>No personal library items yet</h3>
            <p class="muted">
              Connect Jellyfin or Plex in the Companion Server Admin panel and select Sync Now to bring your personal media collection here.
            </p>
            <div class="status-banner-actions">
              <button type="button" class="focusable primary-btn" onClick={handleSyncNow}>
                Sync Now
              </button>
              <button type="button" class="focusable secondary-btn" onClick={onOpenSettings}>
                Server Settings
              </button>
            </div>
          </div>
        ) : null}

        {!loading && !error && items.length > 0 ? (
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
        ) : null}
      </div>
    </section>
  );
}
