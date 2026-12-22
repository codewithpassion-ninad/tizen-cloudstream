import { h } from "preact";
import { useCallback, useEffect, useRef, useState } from "preact/hooks";
import {
  ApiClient,
  clearSearchHistory,
  loadSearchHistory,
  pushSearchHistory
} from "../api/client";
import { MediaCardDto, V4PersonDetails, V4PersonResult } from "../api/types";
import { Icon } from "./Icons";
import { MediaCard } from "./MediaCard";

interface SearchViewProps {
  apiClient: ApiClient;
  region: string;
  onSelectTitle: (id: string) => void;
}

const DISCOVERY_HINTS = [
  { label: "Sci-Fi", query: "Sci-Fi", type: "" },
  { label: "Blender Open Movies", query: "Big Buck Bunny", type: "MOVIE" },
  { label: "Anime Series", query: "Anime", type: "ANIME" },
  { label: "4K & 1080p Classics", query: "Sintel", type: "MOVIE" }
];

function makeInitials(name: string): string {
  const words = (name || "?").trim().split(/\s+/).filter(Boolean);
  if (words.length >= 2) {
    return (words[0].charAt(0) + words[1].charAt(0)).toUpperCase();
  }
  return (name || "?").trim().slice(0, 2).toUpperCase();
}

function PersonAvatar(props: { apiClient: ApiClient; name: string; artworkUrl?: string | null; large?: boolean }) {
  const { apiClient, name, artworkUrl, large } = props;
  const resolved = artworkUrl ? apiClient.artworkUrl(artworkUrl, null, 180) : "";
  const [imgErr, setImgErr] = useState(false);

  useEffect(() => {
    setImgErr(false);
  }, [resolved]);

  const cls = large ? "person-avatar person-avatar-lg" : "person-avatar";
  if (resolved && !imgErr) {
    return (
      <div class={cls}>
        <img src={resolved} alt={name} onError={() => setImgErr(true)} />
      </div>
    );
  }
  return <div class={cls + " person-avatar-fallback"}>{makeInitials(name)}</div>;
}

export function SearchView(props: SearchViewProps) {
  const { apiClient, region, onSelectTitle } = props;
  const [query, setQuery] = useState("");
  const [typeFilter, setTypeFilter] = useState("");
  const [results, setResults] = useState<MediaCardDto[]>([]);
  const [peopleResults, setPeopleResults] = useState<V4PersonResult[]>([]);
  const [selectedPerson, setSelectedPerson] = useState<V4PersonDetails | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [searched, setSearched] = useState(false);
  const [history, setHistory] = useState<string[]>(() => loadSearchHistory());
  const debounceRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const searchSeqRef = useRef(0);

  const resetSearchState = useCallback((clearInput: boolean) => {
    if (debounceRef.current !== null) {
      clearTimeout(debounceRef.current);
      debounceRef.current = null;
    }
    searchSeqRef.current += 1;
    if (clearInput) {
      setQuery("");
    }
    setResults([]);
    setPeopleResults([]);
    setSelectedPerson(null);
    setSearched(false);
    setError(null);
    setLoading(false);
  }, []);

  const runSearch = useCallback(
    (overrideQuery?: string, overrideType?: string, recordHistory = true) => {
      if (debounceRef.current !== null) {
        clearTimeout(debounceRef.current);
        debounceRef.current = null;
      }
      const q = (overrideQuery !== undefined ? overrideQuery : query).trim();
      if (!q) {
        resetSearchState(false);
        return;
      }
      const activeType = overrideType !== undefined ? overrideType : typeFilter;
      const seq = ++searchSeqRef.current;
      setLoading(true);
      setError(null);
      setSearched(true);
      if (recordHistory) {
        setHistory(pushSearchHistory(q));
      }

      if (activeType === "PEOPLE") {
        setResults([]);
        setSelectedPerson(null);
        apiClient
          .searchPeopleV4(q)
          .then((people) => {
            if (seq !== searchSeqRef.current) return;
            setPeopleResults(people || []);
            setLoading(false);
          })
          .catch((err) => {
            if (seq !== searchSeqRef.current) return;
            setError(err instanceof Error ? err.message : String(err));
            setLoading(false);
          });
        return;
      }

      setPeopleResults([]);
      setSelectedPerson(null);
      apiClient
        .searchV4(q, activeType, 1, region)
        .then((res) => {
          if (seq !== searchSeqRef.current) return;
          setResults(res.items || []);
          setLoading(false);
        })
        .catch((err) => {
          if (seq !== searchSeqRef.current) return;
          setError(err instanceof Error ? err.message : String(err));
          setLoading(false);
        });
    },
    [apiClient, query, region, resetSearchState, typeFilter]
  );

  useEffect(() => {
    return () => {
      if (debounceRef.current !== null) {
        clearTimeout(debounceRef.current);
      }
    };
  }, []);

  function handleQueryInput(nextVal: string) {
    setQuery(nextVal);
    if (debounceRef.current !== null) {
      clearTimeout(debounceRef.current);
      debounceRef.current = null;
    }
    const trimmed = nextVal.trim();
    if (!trimmed) {
      resetSearchState(false);
      return;
    }
    debounceRef.current = setTimeout(() => {
      runSearch(trimmed, typeFilter, false);
    }, 350);
  }

  const trimmedQuery = query.trim();
  const showEmptyResults =
    !loading &&
    !error &&
    searched &&
    results.length === 0 &&
    (typeFilter !== "PEOPLE" || (peopleResults.length === 0 && !selectedPerson));

  return (
    <section id="view-search" class="view active">
      <header class="view-header search-view-header">
        <div class="browse-eyebrow">UNIFIED SEARCH</div>
        <h1>Search</h1>
        <p class="muted view-subtitle">
          Search across connected providers, personal libraries, and cast &amp; crew.
        </p>

        <div class="search-hero-panel">
          <div class="search-bar search-bar-elevated">
            <span class="search-input-icon" aria-hidden="true">
              <Icon name="search" size={20} />
            </span>
            <input
              id="search-input"
              class="focusable tv-input search-hero-input"
              type="text"
              placeholder="Search movies, series, anime, or people..."
              value={query}
              onInput={(e) => handleQueryInput((e.target as HTMLInputElement).value)}
              onKeyDown={(e) => {
                if (e.key === "Enter") {
                  e.preventDefault();
                  if (debounceRef.current !== null) {
                    clearTimeout(debounceRef.current);
                    debounceRef.current = null;
                  }
                  runSearch(query, typeFilter, true);
                }
              }}
            />
            {trimmedQuery.length > 0 ? (
              <button
                id="search-clear"
                type="button"
                class="focusable secondary-btn search-clear-btn btn-with-icon"
                aria-label="Clear search"
                onClick={() => resetSearchState(true)}
              >
                <Icon name="close" size={16} />
                <span>Clear</span>
              </button>
            ) : null}
            <button
              id="search-submit"
              type="button"
              class="focusable primary-btn btn-with-icon"
              onClick={() => {
                if (debounceRef.current !== null) {
                  clearTimeout(debounceRef.current);
                  debounceRef.current = null;
                }
                runSearch(query, typeFilter, true);
              }}
            >
              <Icon name="search" size={18} />
              <span>Search</span>
            </button>
          </div>

          <div class="chip-row search-filter-chips" aria-label="Search type filter">
            {[
              { label: "All", value: "" },
              { label: "Movies", value: "MOVIE" },
              { label: "Series", value: "SERIES" },
              { label: "Anime", value: "ANIME" },
              { label: "People", value: "PEOPLE" }
            ].map((f) => (
              <button
                key={f.label}
                type="button"
                class={"focusable chip-btn" + (typeFilter === f.value ? " selected" : "")}
                onClick={() => {
                  if (debounceRef.current !== null) {
                    clearTimeout(debounceRef.current);
                    debounceRef.current = null;
                  }
                  setTypeFilter(f.value);
                  if (query.trim()) {
                    runSearch(query, f.value, false);
                  }
                }}
              >
                {f.label}
              </button>
            ))}
          </div>

          {history.length > 0 ? (
            <div class="history-chip-row">
              <span class="history-label">Recent:</span>
              {history.map((hItem) => (
                <button
                  key={hItem}
                  type="button"
                  class="focusable chip-btn chip-sm"
                  onClick={() => {
                    if (debounceRef.current !== null) {
                      clearTimeout(debounceRef.current);
                      debounceRef.current = null;
                    }
                    setQuery(hItem);
                    runSearch(hItem, typeFilter, true);
                  }}
                >
                  {hItem}
                </button>
              ))}
              <button
                type="button"
                class="focusable chip-btn chip-sm"
                onClick={() => {
                  clearSearchHistory();
                  setHistory([]);
                }}
              >
                Clear History
              </button>
            </div>
          ) : null}
        </div>
      </header>

      <div id="search-results" class="scroll-area">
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

        {error ? (
          <div class="status-banner error-banner" role="alert">
            <div class="status-banner-body">
              <strong>Search failed</strong>
              <p class="muted">{error}</p>
            </div>
            <div class="status-banner-actions">
              <button
                type="button"
                class="focusable primary-btn"
                onClick={() => runSearch(query, typeFilter, false)}
              >
                Retry
              </button>
            </div>
          </div>
        ) : null}

        {!loading && !error && !searched ? (
          <div class="empty-state-card empty-state-rich">
            <div class="empty-icon-circle" aria-hidden="true">
              <Icon name="compass" size={38} />
            </div>
            <h3>Stream-First Unified Search</h3>
            <p class="muted">
              Type a title, genre, or actor above to query all enabled streaming providers and personal media libraries at once.
            </p>
            <div class="chip-row search-hint-chips" aria-label="Quick search suggestions">
              {DISCOVERY_HINTS.map((hint) => (
                <button
                  key={hint.label}
                  type="button"
                  class="focusable chip-btn chip-sm"
                  onClick={() => {
                    if (debounceRef.current !== null) {
                      clearTimeout(debounceRef.current);
                      debounceRef.current = null;
                    }
                    setQuery(hint.query);
                    setTypeFilter(hint.type);
                    runSearch(hint.query, hint.type, true);
                  }}
                >
                  {hint.label}
                </button>
              ))}
            </div>
          </div>
        ) : null}

        {!loading && !error && searched && typeFilter === "PEOPLE" && selectedPerson ? (
          <div>
            <div class="person-detail-card">
              <PersonAvatar
                apiClient={apiClient}
                name={selectedPerson.name}
                artworkUrl={selectedPerson.profileArtworkUrl}
                large={true}
              />
              <div class="person-detail-body">
                <div class="person-detail-top">
                  <div>
                    <div class="browse-eyebrow">PERSON FILMOGRAPHY</div>
                    <h2>{selectedPerson.name}</h2>
                    {selectedPerson.knownForDepartment ? (
                      <div class="person-dept">{selectedPerson.knownForDepartment}</div>
                    ) : null}
                  </div>
                  <button
                    type="button"
                    class="focusable secondary-btn btn-with-icon"
                    onClick={() => setSelectedPerson(null)}
                  >
                    <Icon name="back" size={16} />
                    <span>Back to People Results</span>
                  </button>
                </div>
                {selectedPerson.biography ? (
                  <p class="muted person-bio">{selectedPerson.biography.slice(0, 320)}</p>
                ) : null}
              </div>
            </div>

            <div class="section-header-row">
              <div class="section-title">Credits</div>
              <div class="section-count muted">{selectedPerson.credits.length} titles</div>
            </div>
            <div class="grid-area">
              {selectedPerson.credits.map((item) => (
                <MediaCard
                  key={"person-credit:" + item.canonicalId}
                  item={item}
                  apiClient={apiClient}
                  onSelect={onSelectTitle}
                />
              ))}
            </div>
          </div>
        ) : null}

        {!loading && !error && searched && typeFilter === "PEOPLE" && !selectedPerson && peopleResults.length > 0 ? (
          <div>
            <div class="section-header-row">
              <div class="section-title">People Matching &ldquo;{trimmedQuery}&rdquo;</div>
              <div class="section-count muted">{peopleResults.length} found</div>
            </div>
            <div class="grid-area">
              {peopleResults.map((person) => (
                <button
                  key={person.personId}
                  type="button"
                  class="focusable person-card"
                  onClick={() => {
                    const seq = searchSeqRef.current;
                    setLoading(true);
                    apiClient
                      .getPersonDetailsV4(person.personId)
                      .then((details) => {
                        if (seq !== searchSeqRef.current) return;
                        setSelectedPerson(details);
                        setLoading(false);
                      })
                      .catch((err) => {
                        if (seq !== searchSeqRef.current) return;
                        setError(err instanceof Error ? err.message : String(err));
                        setLoading(false);
                      });
                  }}
                >
                  <PersonAvatar
                    apiClient={apiClient}
                    name={person.name}
                    artworkUrl={person.profileArtworkUrl}
                  />
                  <div class="person-card-name">{person.name}</div>
                  <div class="person-card-dept">{person.knownForDepartment || "Cast & Crew"}</div>
                  {person.knownForTitles && person.knownForTitles.length > 0 ? (
                    <div class="person-card-known muted">
                      {person.knownForTitles.slice(0, 2).join(" • ")}
                    </div>
                  ) : null}
                </button>
              ))}
            </div>
          </div>
        ) : null}

        {showEmptyResults ? (
          <div class="empty-state-card empty-state-rich">
            <div class="empty-icon-circle" aria-hidden="true">
              <Icon name="search" size={38} />
            </div>
            <h3>No matching titles found</h3>
            <p class="muted">
              Nothing relevant matched &ldquo;{trimmedQuery}&rdquo;
              {typeFilter ? " in this category" : ""}. Try another spelling, clear the search, or expand to all types.
            </p>
            <div class="status-banner-actions">
              <button
                type="button"
                class="focusable primary-btn"
                onClick={() => resetSearchState(true)}
              >
                Clear Search
              </button>
              {typeFilter !== "" ? (
                <button
                  type="button"
                  class="focusable secondary-btn"
                  onClick={() => {
                    if (debounceRef.current !== null) {
                      clearTimeout(debounceRef.current);
                      debounceRef.current = null;
                    }
                    setTypeFilter("");
                    runSearch(query, "", false);
                  }}
                >
                  Show All Types
                </button>
              ) : null}
            </div>
          </div>
        ) : null}

        {!loading && !error && results.length > 0 ? (
          <div>
            <div class="section-header-row">
              <div class="section-title">Results for &ldquo;{trimmedQuery}&rdquo;</div>
              <div class="section-count muted">{results.length} titles</div>
            </div>
            <div class="grid-area">
              {results.map((item) => (
                <MediaCard
                  key={item.canonicalId + ":" + item.id}
                  item={item}
                  apiClient={apiClient}
                  onSelect={onSelectTitle}
                />
              ))}
            </div>
          </div>
        ) : null}
      </div>
    </section>
  );
}
