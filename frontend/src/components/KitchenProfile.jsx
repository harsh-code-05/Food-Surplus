import { useEffect, useState } from 'react';
import { Store } from 'lucide-react';
import { api } from '../api/client';
import { isDefaultIndiaLocation } from '../constants/locations';
import { LocationPicker } from './LocationPicker';

export function KitchenProfile({ location, address, usePickup }) {
  const [saved, setSaved] = useState(null);
  const [draft, setDraft] = useState(null);
  const [point, setPoint] = useState(location);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let active = true;
    api
      .kitchen()
      .then((data) => {
        if (active) setSaved(data);
      })
      .catch((error) => {
        if (active) {
          setMessage(
            error instanceof Error && error.message
              ? error.message
              : 'Unable to load kitchen details.',
          );
        }
      });
    return () => {
      active = false;
    };
  }, [attempt]);

  function start(data) {
    setMessage('');
    setDraft({ ...data, address: data.address || address });
    setPoint(
      data.latitude != null && data.longitude != null
        ? { label: data.address, latitude: data.latitude, longitude: data.longitude }
        : location,
    );
  }

  async function submit(e) {
    e.preventDefault();
    if (!draft || busy) return;
    if (isDefaultIndiaLocation(point)) {
      setMessage('Choose your pickup point on the map.');
      return;
    }
    setBusy(true);
    try {
      const result = await api.saveKitchen({ ...draft, latitude: point.latitude, longitude: point.longitude });
      setSaved(result);
      setDraft(null);
      setMessage('Kitchen saved. Use this address to fill your next listing.');
    } catch (error) {
      setMessage(error instanceof Error ? error.message : 'Could not save your changes.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="kitchen-profile" aria-label="Restaurant profile">
      <div className="profile-row">
        <Store size={22} aria-hidden="true" />
        <div>
          <strong>{saved?.name || 'Kitchen profile'}</strong>
          <p>{saved?.address || 'Save your regular pickup point and contact number.'}</p>
        </div>
        {saved && !draft && (
          <>
            {saved.latitude != null && saved.longitude != null && (
              <button
                className="btn btn-primary btn-sm"
                onClick={() => {
                  usePickup(saved.address, {
                    latitude: saved.latitude,
                    longitude: saved.longitude,
                    label: saved.address,
                  });
                  setMessage('Address and map pin copied into the listing form.');
                }}
              >
                Use this address
              </button>
            )}
            <button className="btn btn-secondary btn-sm" onClick={() => start(saved)}>
              Edit profile
            </button>
          </>
        )}
        {!saved && message && (
          <button className="btn btn-secondary" onClick={() => setAttempt((n) => n + 1)}>
            Retry
          </button>
        )}
      </div>
      {draft && (
        <form className="form-stack" onSubmit={submit}>
          <div className="form-grid">
            <label>
              Kitchen name
              <input
                className="input"
                required
                maxLength={150}
                value={draft.name}
                onChange={(e) => setDraft({ ...draft, name: e.target.value })}
              />
            </label>
            <label>
              Contact number
              <input
                type="tel"
                className="input"
                required
                maxLength={30}
                value={draft.phone}
                onChange={(e) => setDraft({ ...draft, phone: e.target.value })}
              />
            </label>
          </div>
          <p>Customers see the kitchen name. NGOs see the phone number after accepting a donation.</p>
          <label>
            Regular pickup address
            <input
              className="input"
              required
              maxLength={500}
              value={draft.address}
              onChange={(e) => setDraft({ ...draft, address: e.target.value })}
            />
          </label>
          <LocationPicker value={point} onChange={setPoint} fieldLabel="Restaurant location" />
          <div className="dashboard-actions">
            <button className="btn btn-primary" disabled={busy}>
              {busy ? 'Saving…' : 'Save kitchen'}
            </button>
            <button
              type="button"
              className="btn btn-secondary"
              disabled={busy}
              onClick={() => {
                setDraft(null);
                setMessage('');
              }}
            >
              Cancel
            </button>
          </div>
        </form>
      )}
      {message && <p role="status">{message}</p>}
    </section>
  );
}
