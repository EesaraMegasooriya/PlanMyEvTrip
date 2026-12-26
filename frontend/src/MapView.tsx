import type { Feature, FeatureCollection } from 'geojson';
import maplibregl, { type GeoJSONSource, type LngLatBoundsLike } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { useEffect, useRef, useState } from 'react';
import { avoid, fitOf, statusOf, type Car, type LiveMap, type ReportMap, type Spot, type Station } from './lib';

export type Focus = { points: [number, number][]; maxZoom: number };
type Padding = { top: number; bottom: number; left: number; right: number };
type Props = {
  stations: Station[]; live: LiveMap; reports: ReportMap; car: Car | null; selected: Station | null; center: Spot | null;
  line: [number, number][] | null; ends: (Spot | null)[]; focus: Focus | null; padding: () => Padding;
  onSelect: (id: string) => void; onEmpty: () => void; onHold: (lat: number, lng: number) => void;
  onView: (v: { west: number; east: number; south: number; north: number }) => void;
};
const EMPTY: FeatureCollection = { type: 'FeatureCollection', features: [] };
export const SRI_LANKA: Focus = { points: [[79.6, 5.9], [81.9, 9.85]], maxZoom: 9 };

export default function MapView(p: Props) {
  const box = useRef<HTMLDivElement>(null);
  const [map, setMap] = useState<maplibregl.Map | null>(null);
  const latest = useRef(p);
  useEffect(() => { latest.current = p; });

  useEffect(() => {
    const m = new maplibregl.Map({
      container: box.current!, style: 'https://tiles.openfreemap.org/styles/positron', center: [80.7, 7.8], zoom: 6.6, minZoom: 4.5,
      dragRotate: false, pitchWithRotate: false, touchPitch: false,
      attributionControl: { compact: true, customAttribution: 'Stations: © OpenStreetMap contributors, Open Charge Map (CC BY 4.0), PUCSL and operator websites' },
    });
    m.touchZoomRotate.disableRotation();
    m.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
    const view = () => {
      const pad = latest.current.padding(), c = m.getContainer();
      const a = m.unproject([pad.left - 25, pad.top - 25]), b = m.unproject([c.clientWidth - pad.right + 25, c.clientHeight - pad.bottom + 25]);
      latest.current.onView({ west: a.lng, east: b.lng, south: b.lat, north: a.lat });
    };
    m.on('load', () => {
      m.addSource('route', { type: 'geojson', data: EMPTY });
      m.addLayer({ id: 'route', type: 'line', source: 'route', layout: { 'line-join': 'round', 'line-cap': 'round' }, paint: { 'line-color': '#2563eb', 'line-width': 5, 'line-opacity': 0.75 } });
      m.addSource('s', { type: 'geojson', data: EMPTY, cluster: true, clusterMaxZoom: 10, clusterRadius: 38, clusterProperties: { free: ['+', ['get', 'free']] } });
      m.addLayer({ id: 'cluster', type: 'circle', source: 's', filter: ['has', 'point_count'], paint: {
        'circle-color': '#00102a', 'circle-radius': ['step', ['get', 'point_count'], 15, 10, 19, 40, 24],
        'circle-stroke-width': 3, 'circle-stroke-color': ['case', ['>', ['get', 'free'], 0], '#22c55e', '#ffffff'] } });
      m.addLayer({ id: 'count', type: 'symbol', source: 's', filter: ['has', 'point_count'],
        layout: { 'text-field': ['get', 'point_count_abbreviated'], 'text-font': ['Noto Sans Bold'], 'text-size': 13, 'text-allow-overlap': true }, paint: { 'text-color': '#ffffff' } });
      m.addLayer({ id: 'one', type: 'circle', source: 's', filter: ['!', ['has', 'point_count']], paint: {
        'circle-color': ['get', 'color'], 'circle-radius': ['interpolate', ['linear'], ['zoom'], 6, 6, 13, 10], 'circle-stroke-width': 2.5, 'circle-stroke-color': '#ffffff',
        'circle-opacity': ['case', ['get', 'sure'], 1, 0.5] } });
      m.addSource('sel', { type: 'geojson', data: EMPTY });
      m.addLayer({ id: 'sel', type: 'circle', source: 'sel', paint: { 'circle-color': ['get', 'color'], 'circle-radius': 13, 'circle-stroke-width': 5, 'circle-stroke-color': '#00102a' } });
      setMap(m);
      view();
    });
    m.on('moveend', view);
    let held = false, timer = 0;
    const hold = (e: { lngLat: maplibregl.LngLat }) => latest.current.onHold(e.lngLat.lat, e.lngLat.lng);
    const stop = () => clearTimeout(timer);
    m.on('contextmenu', e => { if (!held) hold(e); });
    m.on('touchstart', e => { stop(); held = false; if (e.points.length === 1) timer = window.setTimeout(() => { held = true; hold(e); }, 650); });
    for (const t of ['touchmove', 'touchend', 'touchcancel', 'movestart'] as const) m.on(t, stop);
    m.on('click', async e => {
      if (held) { held = false; return; }
      if (!m.getLayer('one')) return;
      const r = 12, hits = m.queryRenderedFeatures([[e.point.x - r, e.point.y - r], [e.point.x + r, e.point.y + r]], { layers: ['one', 'cluster'] });
      const near = (f: Feature) => { const q = m.project((f.geometry as GeoJSON.Point).coordinates as [number, number]); return Math.hypot(q.x - e.point.x, q.y - e.point.y); };
      const hit = hits.sort((a, b) => near(a) - near(b))[0];
      if (!hit) { latest.current.onEmpty(); return; }
      if (hit.properties.id) { latest.current.onSelect(hit.properties.id); return; }
      const zoom = await (m.getSource('s') as GeoJSONSource).getClusterExpansionZoom(hit.properties.cluster_id);
      const at = (hit.geometry as GeoJSON.Point).coordinates as [number, number];
      m.fitBounds([at, at], { padding: latest.current.padding(), maxZoom: zoom + 0.5 });
    });
    m.on('mousemove', e => { if (m.getLayer('one')) m.getCanvas().style.cursor = m.queryRenderedFeatures(e.point, { layers: ['one', 'cluster'] }).length ? 'pointer' : ''; });
    return () => { stop(); m.remove(); };
  }, []);

  const color = (s: Station) => avoid(p.reports, p.live, s.id) ? '#dc2626' : ({ AVAILABLE: '#16a34a', CHARGING: '#d97706', INOPERATIVE: '#dc2626', OUTOFORDER: '#dc2626' })[statusOf(p.live, s.id) ?? ''] ?? '#475b76';
  const point = (s: Station): Feature => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [s.lng, s.lat] }, properties: {
    id: s.id, color: color(s), free: statusOf(p.live, s.id) === 'AVAILABLE' ? 1 : 0, sure: !p.car?.plugs.length || fitOf(s, p.car.plugs).fit !== 'unknown' } });
  useEffect(() => {
    if (map) (map.getSource('s') as GeoJSONSource).setData({ type: 'FeatureCollection', features: p.stations.map(point) });
  }, [map, p.stations, p.live, p.reports, p.car]);
  useEffect(() => {
    if (map) (map.getSource('sel') as GeoJSONSource).setData({ type: 'FeatureCollection', features: p.selected ? [point(p.selected)] : [] });
  }, [map, p.selected, p.live, p.reports]);
  useEffect(() => {
    if (map) (map.getSource('route') as GeoJSONSource).setData(p.line ? { type: 'Feature', geometry: { type: 'LineString', coordinates: p.line }, properties: {} } : EMPTY);
  }, [map, p.line]);
  const [from, to] = p.ends;
  useEffect(() => {
    if (!map) return;
    const pins = ([[p.center, '#2563eb'], [from, '#00102a'], [to, '#b3151b']] as const).flatMap(([s, c]) => (s ? [new maplibregl.Marker({ color: c }).setLngLat([s.lng, s.lat]).addTo(map)] : []));
    return () => pins.forEach(x => x.remove());
  }, [map, p.center, from, to]);
  useEffect(() => {
    if (!map || !p.focus) return;
    const b = new maplibregl.LngLatBounds();
    p.focus.points.forEach(x => b.extend(x));
    map.fitBounds(b as LngLatBoundsLike, { padding: latest.current.padding(), maxZoom: p.focus.maxZoom, duration: matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 700 });
  }, [map, p.focus]);
  return <div className="map" ref={box} data-ready={map ? 'yes' : 'no'} role="region" aria-label="Map of chargers" />;
}
