interface BrandMarkProps {
  variant?: 'pine' | 'light';
  size?: number;
}

export function BrandMark({ variant = 'pine', size = 32 }: BrandMarkProps) {
  const isLight = variant === 'light';

  return (
    <span
      className={`brand-mark ${isLight ? 'brand-mark-light' : ''}`}
      style={{ width: size, height: size }}
      aria-hidden="true"
    >
      <svg
        width={Math.round(size * 0.62)}
        height={Math.round(size * 0.62)}
        viewBox="0 0 24 24"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
      >
        {/* Minimal botanical leaf rising above a crisp meal bowl */}
        <path
          d="M12 12C12 8.2 14.5 5 18.5 4.5C18.5 8.6 15.8 11.4 12 12Z"
          fill="currentColor"
          fillOpacity="0.92"
        />
        <path
          d="M12 12C12 9 10.2 6.8 7 6.5C7 9.6 9.1 11.6 12 12Z"
          fill="currentColor"
          fillOpacity="0.62"
        />
        <path
          d="M4.5 13.5H19.5C19.2 17.6 15.9 20 12 20C8.1 20 4.8 17.6 4.5 13.5Z"
          stroke="currentColor"
          strokeWidth="1.9"
          strokeLinejoin="round"
        />
        <path
          d="M9 20.2H15"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinecap="round"
        />
      </svg>
    </span>
  );
}
