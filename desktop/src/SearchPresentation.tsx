import { CircleAlert, Link2, LoaderCircle, Search, SearchX } from 'lucide-react';
import type { ReactNode } from 'react';

const stateIcons = {
  idle: Search,
  empty: SearchX,
  loading: LoaderCircle,
  error: CircleAlert,
  connection: Link2,
};

export function SearchStatus({
  kind,
  label,
  detail,
  action,
}: {
  kind: keyof typeof stateIcons;
  label: string;
  detail?: string;
  action?: ReactNode;
}) {
  const Icon = stateIcons[kind];
  return (
    <div className="search-status" data-kind={kind}>
      <span className="search-status-icon"><Icon aria-hidden="true" /></span>
      <div role={kind === 'error' ? 'alert' : 'status'}>
        <p className="search-status-label">{label}</p>
        {detail && <p className="search-status-detail">{detail}</p>}
      </div>
      {action}
    </div>
  );
}
