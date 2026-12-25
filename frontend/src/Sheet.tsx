import { useEffect, useRef, type ReactNode } from 'react';

export type Snap = 'peek' | 'half' | 'full';
export const TABS = 60;
const SEARCH = 78;

export function sheetHeight(snap: Snap, vh: number, tall: boolean) {
  const full = vh - TABS - (tall ? 12 : SEARCH);
  return snap === 'full' ? full : Math.min(full, snap === 'half' ? Math.round(vh * 0.46) : 116);
}

/** On phones: a panel to drag up and down. On wide screens the same content is a side panel. */
export default function Sheet({ snap, setSnap, vh, tall, phone, viewKey, head, children }: {
  snap: Snap; setSnap: (s: Snap) => void; vh: number; tall: boolean; phone: boolean; viewKey: string; head: ReactNode; children: ReactNode;
}) {
  const el = useRef<HTMLElement>(null), body = useRef<HTMLDivElement>(null);
  const drag = useRef<{ y: number; h: number; moved: boolean; lastY: number; lastT: number; speed: number } | null>(null);
  const suppressClick = useRef(false);
  const height = sheetHeight(snap, vh, tall);
  useEffect(() => { body.current?.scrollTo(0, 0); }, [viewKey]);
  const order: Snap[] = ['peek', 'half', 'full'];

  const end = () => {
    const d = drag.current, node = el.current;
    drag.current = null;
    if (!d || !node) return;
    node.classList.remove('dragging');
    node.style.height = `${height}px`;
    if (!d.moved) return;
    suppressClick.current = true;
    setTimeout(() => { suppressClick.current = false; }, 50);
    const now = d.h + d.y - d.lastY;
    const by = (s: Snap) => Math.abs(sheetHeight(s, vh, tall) - (now + d.speed * 180)); // a flick carries on a little
    setSnap(order.reduce((a, b) => (by(b) < by(a) ? b : a)));
  };
  return (
    <section className="sheet" ref={el} style={phone ? { height } : undefined}>
      <div className="grab"
        onPointerDown={e => {
          if (!phone || e.button !== 0 || (e.target as HTMLElement).closest('.sheethead button, .sheethead a')) return;
          drag.current = { y: e.clientY, h: el.current!.offsetHeight, moved: false, lastY: e.clientY, lastT: e.timeStamp, speed: 0 };
          e.currentTarget.setPointerCapture(e.pointerId);
        }}
        onPointerMove={e => {
          const d = drag.current;
          if (!d) return;
          if (!d.moved && Math.abs(e.clientY - d.y) < 5) return;
          d.moved = true;
          d.speed = (d.lastY - e.clientY) / Math.max(1, e.timeStamp - d.lastT);
          d.lastY = e.clientY; d.lastT = e.timeStamp;
          el.current!.classList.add('dragging');
          el.current!.style.height = `${Math.max(90, Math.min(sheetHeight('full', vh, tall), d.h + d.y - e.clientY))}px`;
        }}
        onPointerUp={e => { const tap = drag.current && !drag.current.moved; end(); if (tap && !(e.target as HTMLElement).closest('.handle')) setSnap(snap === 'peek' ? 'half' : snap); }}
        onPointerCancel={end}>
        <button type="button" className="handle" aria-label={snap === 'full' ? 'Make the panel smaller' : 'Make the panel bigger'}
          onClick={() => { if (!suppressClick.current) setSnap(snap === 'peek' ? 'half' : snap === 'half' ? 'full' : 'half'); }}
          onKeyDown={e => {
            const i = order.indexOf(snap);
            if (e.key === 'ArrowUp' && i < 2) setSnap(order[i + 1]!);
            if (e.key === 'ArrowDown' && i > 0) setSnap(order[i - 1]!);
          }}><i /></button>
        <div className="sheethead">{head}</div>
      </div>
      <div className="sheetbody" ref={body}>{children}</div>
    </section>
  );
}
