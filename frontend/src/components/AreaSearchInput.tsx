import { useEffect, useRef, useState } from 'react';
import { AlertCircle, Loader2, MapPin, Search, X } from 'lucide-react';
import { searchNominatimIndia, type NominatimPlace } from '../utils/nominatim';

interface AreaSearchInputProps {
  placeholder: string;
  ariaLabel: string;
  onSelect: (place: NominatimPlace) => void;
  onError?: (message: string | null) => void;
}

export function AreaSearchInput({
  placeholder,
  ariaLabel,
  onSelect,
  onError,
}: AreaSearchInputProps) {
  const [query, setQuery] = useState('');
  const [results, setResults] = useState<NominatimPlace[]>([]);
  const [isSearching, setIsSearching] = useState(false);
  const [hasSearched, setHasSearched] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [isDropdownOpen, setIsDropdownOpen] = useState(false);

  const wrapRef = useRef<HTMLDivElement | null>(null);
  const skipNextSearchRef = useRef(false);
  const onErrorRef = useRef(onError);
  onErrorRef.current = onError;

  useEffect(() => {
    function handleOutsideClick(event: MouseEvent) {
      if (wrapRef.current && !wrapRef.current.contains(event.target as Node)) {
        setIsDropdownOpen(false);
      }
    }
    document.addEventListener('mousedown', handleOutsideClick);
    return () => document.removeEventListener('mousedown', handleOutsideClick);
  }, []);

  useEffect(() => {
    if (skipNextSearchRef.current) {
      skipNextSearchRef.current = false;
      return;
    }

    const trimmed = query.trim();
    if (trimmed.length < 2) {
      setResults([]);
      setIsSearching(false);
      setHasSearched(false);
      setSearchError(null);
      setIsDropdownOpen(false);
      return;
    }

    const controller = new AbortController();
    setIsSearching(true);
    setSearchError(null);
    setIsDropdownOpen(true);

    const timeoutId = window.setTimeout(() => {
      searchNominatimIndia(trimmed, controller.signal)
        .then((places) => {
          setResults(places);
          setHasSearched(true);
          setSearchError(null);
          setIsDropdownOpen(true);
          onErrorRef.current?.(null);
        })
        .catch((err) => {
          if (err instanceof DOMException && err.name === 'AbortError') return;
          const message =
            err instanceof Error && err.message
              ? err.message
              : 'Area search is temporarily unavailable. Use GPS or try again.';
          setResults([]);
          setHasSearched(true);
          setSearchError(message);
          setIsDropdownOpen(true);
          onErrorRef.current?.(message);
        })
        .finally(() => {
          setIsSearching(false);
        });
    }, 350);

    return () => {
      window.clearTimeout(timeoutId);
      controller.abort();
    };
  }, [query]);

  function choosePlace(place: NominatimPlace) {
    skipNextSearchRef.current = true;
    setQuery(place.shortLabel);
    setSearchError(null);
    setIsDropdownOpen(false);
    onSelect(place);
  }

  const trimmedLength = query.trim().length;
  const shouldRenderDropdown =
    isDropdownOpen && trimmedLength >= 2 && (isSearching || searchError !== null || hasSearched);

  return (
    <div ref={wrapRef} className="location-search-wrap">
      <div className="input-wrap">
        <span className="input-icon-left" aria-hidden="true">
          {isSearching ? <Loader2 size={15} className="spin" /> : <Search size={15} strokeWidth={2} />}
        </span>
        <input
          type="text"
          className="input input-has-left input-has-right"
          placeholder={placeholder}
          aria-label={ariaLabel}
          value={query}
          onFocus={() => {
            if (trimmedLength >= 2) setIsDropdownOpen(true);
          }}
          onChange={(e) => setQuery(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && results.length > 0 && isDropdownOpen) {
              e.preventDefault();
              choosePlace(results[0]);
            } else if (e.key === 'Escape') {
              setIsDropdownOpen(false);
            }
          }}
        />
        {query && (
          <button
            type="button"
            className="input-toggle-btn"
            aria-label="Clear search"
            onClick={() => {
              setQuery('');
              setResults([]);
              setHasSearched(false);
              setSearchError(null);
              setIsDropdownOpen(false);
            }}
          >
            <X size={15} strokeWidth={2} />
          </button>
        )}
      </div>

      {shouldRenderDropdown && (
        <ul className="location-suggestions" role="listbox" aria-label="Area search suggestions">
          {isSearching ? (
            <li className="location-suggestion-status">
              <Loader2 size={14} className="spin" aria-hidden="true" />
              <span>Searching...</span>
            </li>
          ) : searchError ? (
            <li className="location-suggestion-status location-suggestion-error" role="status">
              <AlertCircle size={14} strokeWidth={2} aria-hidden="true" />
              <span>{searchError}</span>
            </li>
          ) : results.length === 0 ? (
            <li className="location-suggestion-status">
              <span>No matching places found</span>
            </li>
          ) : (
            results.map((place) => (
              <li key={place.placeId}>
                <button
                  type="button"
                  role="option"
                  aria-selected={false}
                  className="location-suggestion-item"
                  onClick={() => choosePlace(place)}
                >
                  <MapPin size={14} strokeWidth={2} className="location-suggestion-icon" aria-hidden="true" />
                  <span>{place.displayName}</span>
                </button>
              </li>
            ))
          )}
        </ul>
      )}
    </div>
  );
}
