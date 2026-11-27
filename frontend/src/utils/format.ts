import { ApiClientError } from '../api/client';

const IST_TIME_FORMAT = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  hour: 'numeric',
  minute: '2-digit',
  hour12: true,
});

const IST_DATE_FORMAT = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  day: 'numeric',
  month: 'short',
});

const IST_YMD_FORMAT = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Kolkata',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

const IST_HM_24_FORMAT = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Kolkata',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
});

export function formatInr(amount: number): string {
  return `₹${amount}`;
}

export function formatDistanceKm(distanceKm: number): string {
  return `${distanceKm.toFixed(1)} km away`;
}

export function formatIstTime(iso: string): string {
  return IST_TIME_FORMAT.format(new Date(iso));
}

export function formatIstDateTime(iso: string): string {
  const date = new Date(iso);
  return `${IST_DATE_FORMAT.format(date)}, ${IST_TIME_FORMAT.format(date)} IST`;
}

export function formatIstPickupWindow(startIso: string, endIso: string): string {
  const startDate = new Date(startIso);
  const endDate = new Date(endIso);
  return `${IST_DATE_FORMAT.format(startDate)}, ${IST_TIME_FORMAT.format(startDate)} – ${IST_TIME_FORMAT.format(endDate)} IST`;
}

export function formatLocalTimeShort(timeStr: string): string {
  const [hourStr = '00', minStr = '00'] = timeStr.split(':');
  const hour = Number(hourStr);
  const minute = Number(minStr);
  const period = hour >= 12 ? 'PM' : 'AM';
  const hour12 = hour % 12 === 0 ? 12 : hour % 12;
  return `${hour12}:${String(minute).padStart(2, '0')} ${period}`;
}

export function toIstIsoString(dateYmd: string, timeHm: string): string {
  const normalizedTime = timeHm.length === 5 ? `${timeHm}:00` : timeHm;
  return `${dateYmd}T${normalizedTime}+05:30`;
}

export function getDefaultListingIstSchedule(): {
  pickupDate: string;
  pickupStart: string;
  sellUntil: string;
  pickupEnd: string;
  safeTill: string;
} {
  const now = new Date();
  const [hourStr, minStr] = IST_HM_24_FORMAT.format(now).split(':');
  const currentMinutes = Number(hourStr) * 60 + Number(minStr);

  // If late evening in IST, default to tomorrow's daytime window so same-day IST validation always passes.
  if (currentMinutes >= 19 * 60 + 30) {
    const tomorrow = new Date(now.getTime() + 24 * 60 * 60 * 1000);
    return {
      pickupDate: IST_YMD_FORMAT.format(tomorrow),
      pickupStart: '11:00',
      sellUntil: '13:00',
      pickupEnd: '15:00',
      safeTill: '16:30',
    };
  }

  const startMinutes = Math.min(20 * 60, Math.ceil((currentMinutes + 15) / 15) * 15);
  const sellUntilMinutes = Math.min(22 * 60, startMinutes + 90);
  const endMinutes = Math.min(23 * 60, startMinutes + 180);
  const safeTillMinutes = Math.min(23 * 60 + 45, endMinutes + 60);

  return {
    pickupDate: IST_YMD_FORMAT.format(now),
    pickupStart: minutesToHm(startMinutes),
    sellUntil: minutesToHm(sellUntilMinutes),
    pickupEnd: minutesToHm(endMinutes),
    safeTill: minutesToHm(safeTillMinutes),
  };
}

export function formatCountdown(expiresAtIso: string, nowMs: number): { label: string; isExpired: boolean } {
  const remainingSec = Math.floor((new Date(expiresAtIso).getTime() - nowMs) / 1000);
  if (remainingSec <= 0) {
    return { label: 'Expired', isExpired: true };
  }
  const hours = Math.floor(remainingSec / 3600);
  const mins = Math.floor((remainingSec % 3600) / 60);
  const secs = remainingSec % 60;
  if (hours > 0) {
    return {
      label: `${hours}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`,
      isExpired: false,
    };
  }
  return {
    label: `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`,
    isExpired: false,
  };
}

function minutesToHm(totalMinutes: number): string {
  const h = Math.floor(totalMinutes / 60);
  const m = totalMinutes % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

export function formatApiError(err: unknown, fallback: string): string {
  if (err instanceof ApiClientError) {
    if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
      const details = Object.entries(err.fieldErrors)
        .map(([field, msg]) => `${field}: ${msg}`)
        .join(' · ');
      return `${err.message} (${details})`;
    }
    return err.message;
  }
  return fallback;
}
