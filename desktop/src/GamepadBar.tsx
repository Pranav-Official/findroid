import type { ControllerStyle } from './model';

export type GlyphId =
  | 'confirm'
  | 'back'
  | 'secondary'
  | 'tertiary'
  | 'bumpers'
  | 'triggers'
  | 'dpad'
  | 'menu'
  | 'view';

export interface ControlHint {
  glyph: GlyphId;
  label: string;
}

export function GamepadGlyph({ glyph, style }: { glyph: GlyphId; style: ControllerStyle }) {
  if (glyph === 'bumpers') {
    return (
      <span className="gp-cap-pair" aria-hidden="true">
        <span className="gp-cap">{style === 'playstation' ? 'L1' : 'LB'}</span>
        <span className="gp-cap">{style === 'playstation' ? 'R1' : 'RB'}</span>
      </span>
    );
  }
  if (glyph === 'triggers') {
    return (
      <span className="gp-cap-pair" aria-hidden="true">
        <span className="gp-cap">{style === 'playstation' ? 'L2' : 'LT'}</span>
        <span className="gp-cap">{style === 'playstation' ? 'R2' : 'RT'}</span>
      </span>
    );
  }
  if (glyph === 'menu') {
    return (
      <span className="gp-cap" aria-hidden="true">
        {style === 'playstation' ? 'OPT' : '≡'}
      </span>
    );
  }
  if (glyph === 'view') {
    return (
      <span className="gp-cap" aria-hidden="true">
        {style === 'playstation' ? 'SHARE' : 'VIEW'}
      </span>
    );
  }
  if (glyph === 'dpad') {
    return (
      <svg className="gp-svg gp-dpad" viewBox="0 0 24 24" aria-hidden="true">
        <path
          d="M9.5 3.5h5v5.5h5.5v6h-5.5v5.5h-5V15H4v-6h5.5V3.5z"
          fill="currentColor"
          opacity="0.16"
          stroke="currentColor"
          strokeWidth="1.75"
          strokeLinejoin="round"
        />
      </svg>
    );
  }

  if (style === 'playstation') {
    const tone =
      glyph === 'confirm'
        ? 'ps-cross'
        : glyph === 'back'
          ? 'ps-circle'
          : glyph === 'secondary'
            ? 'ps-square'
            : 'ps-triangle';
    return (
      <span className={`gp-face ${tone}`} aria-hidden="true">
        <svg viewBox="0 0 24 24">
          {glyph === 'confirm' && (
            <path d="M7.5 7.5l9 9M16.5 7.5l-9 9" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" />
          )}
          {glyph === 'back' && (
            <circle cx="12" cy="12" r="5.3" fill="none" stroke="currentColor" strokeWidth="2.4" />
          )}
          {glyph === 'secondary' && (
            <rect x="7" y="7" width="10" height="10" rx="1.2" fill="none" stroke="currentColor" strokeWidth="2.3" />
          )}
          {glyph === 'tertiary' && (
            <path
              d="M12 6.4l5.8 10.2H6.2L12 6.4z"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.3"
              strokeLinejoin="round"
            />
          )}
        </svg>
      </span>
    );
  }

  const xbox =
    glyph === 'confirm'
      ? { letter: 'A', tone: 'xb-a' }
      : glyph === 'back'
        ? { letter: 'B', tone: 'xb-b' }
        : glyph === 'secondary'
          ? { letter: 'X', tone: 'xb-x' }
          : { letter: 'Y', tone: 'xb-y' };

  return (
    <span className={`gp-face ${xbox.tone}`} aria-hidden="true">
      {xbox.letter}
    </span>
  );
}

export function GamepadBar({
  hints,
  style,
  inline = false,
  elevated = false,
}: {
  hints: ControlHint[];
  style: ControllerStyle;
  inline?: boolean;
  elevated?: boolean;
}) {
  if (!hints.length) return null;
  return (
    <aside
      className={
        'gamepad-pill' +
        (inline ? ' gamepad-pill-inline' : '') +
        (elevated ? ' gamepad-pill-elevated' : '')
      }
      aria-label="Controller shortcuts"
    >
      {hints.map((hint) => (
        <span className="gamepad-hint" key={`${hint.glyph}-${hint.label}`}>
          <GamepadGlyph glyph={hint.glyph} style={style} />
          <span>{hint.label}</span>
        </span>
      ))}
    </aside>
  );
}
