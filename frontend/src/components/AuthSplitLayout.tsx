import type { ReactNode } from 'react';
import { HeartHandshake, MapPin, Store } from 'lucide-react';
import { BrandMark } from './BrandMark';

interface AuthSplitLayoutProps {
  children: ReactNode;
}

const EDITORIAL_FEATURES = [
  {
    icon: Store,
    title: 'For Kitchens & Bakeries',
    description: 'Publish extra portions in under a minute for charity matching or discounted sale.',
  },
  {
    icon: HeartHandshake,
    title: 'Verified NGO Network',
    description: 'Automated proximity dispatch unlocks contact and pickup slots upon acceptance.',
  },
  {
    icon: MapPin,
    title: 'Neighborhood Pickup',
    description: 'Customers reserve nearby meals and collect using an instant 6-character code.',
  },
];

export function AuthSplitLayout({ children }: AuthSplitLayoutProps) {
  return (
    <section className="auth-split">
      <aside className="auth-editorial" aria-label="Platform highlights">
        <div className="auth-editorial-inner">
          <div className="auth-editorial-brand">
            <BrandMark variant="light" size={34} />
            <span className="auth-editorial-wordmark">Food Surplus</span>
          </div>

          <div className="auth-editorial-copy">
            <h1 className="auth-editorial-headline">
              Surplus food, rescued before it goes to waste.
            </h1>
            <p className="auth-editorial-lead">
              A calm, real-time dispatch bridge connecting hospitality kitchens with verified local NGOs and neighborhood diners.
            </p>
          </div>

          <ul className="auth-feature-list">
            {EDITORIAL_FEATURES.map(({ icon: Icon, title, description }) => (
              <li key={title} className="auth-feature-item">
                <span className="auth-feature-icon" aria-hidden="true">
                  <Icon size={18} strokeWidth={1.9} />
                </span>
                <div>
                  <div className="auth-feature-title">{title}</div>
                  <div className="auth-feature-desc">{description}</div>
                </div>
              </li>
            ))}
          </ul>

          <div className="auth-editorial-caption">
            Built for real-time city redistribution · India
          </div>
        </div>
      </aside>

      <div className="auth-form-pane">
        <div className="auth-form-shell">{children}</div>
      </div>
    </section>
  );
}
