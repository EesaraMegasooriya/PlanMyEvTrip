const PARTS = ['ring', 'arc', 'bolt', 'road', 'car'] as const;

/** The logo's own artwork, cut into parts so each part can move. */
function Mark() {
  return <span className="logomark" aria-hidden="true"><img className="lm-ring dim" src="/logo/ring.webp" alt="" />{PARTS.map(p => <img key={p} className={'lm-' + p} src={`/logo/${p}.webp`} alt="" />)}</span>;
}
/** Full screen, while the first list of chargers loads. */
export function Splash({ leaving }: { leaving: boolean }) {
  return (
    <div className={'splash' + (leaving ? ' leaving' : '')} role="status">
      <Mark /><img className="lm-name" src="/logo/name.webp" alt="PlanMyEvTrip. Find, plan, charge, travel" />
      <span className="charge" aria-hidden="true"><i /></span><span className="sr">Loading chargers</span>
    </div>
  );
}
/** Inside a screen, while one part of it loads. */
export function Loader({ text, small }: { text: string; small?: boolean }) {
  return <div className={'loader' + (small ? ' small' : '')} role="status"><span className="disc"><Mark /></span><span>{text}</span></div>;
}
