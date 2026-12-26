import { expect, test } from 'vitest';
import { ageText, avoid, reportText, type ReportSummary, directionsUrl, loadMapApp, placeUrl, saveMapApp, filterStations, fitOf, longestGap, NO_FILTERS, PLUGS, statusOf, type LiveMap, type Station } from './lib';
import vehicles from './vehicles.json';

const st = (id: string, plugs: string[], more: Partial<Station> = {}): Station => ({
  id, operator: '', name: id, lat: 7, lng: 80, address: '', level: '', sources: [], plugs, currents: [], maxPowerKw: null,
  chargers: [{ source: '', id: '', current: '', powerKw: null, plugs }], ...more,
});
const leaf = ['CHAdeMO', 'Type 1'], byd = ['CCS2', 'Type 2'];

test('matches plugs to the car', () => {
  expect(fitOf(st('a', ['CCS2', 'CHAdeMO']), leaf)).toMatchObject({ fit: 'yes', plugs: ['CHAdeMO'] });
  expect(fitOf(st('a', ['CCS2']), leaf).fit).toBe('no');
  expect(fitOf(st('a', ['CHAdeMO']), byd).fit).toBe('no');
  expect(fitOf(st('a', ['Type 2']), leaf).fit).toBe('adapter');
  expect(fitOf(st('a', ['Type 1']), byd).fit).toBe('adapter');
  expect(fitOf(st('a', ['3-pin socket']), byd).fit).toBe('adapter');
  expect(fitOf(st('a', []), byd).fit).toBe('unknown');
});
test('a second charger with no listed plug means unknown, not "does not fit"', () => {
  const s = st('a', ['CCS2']);
  s.chargers.push({ source: '', id: '', current: '', powerKw: null, plugs: [] });
  expect(fitOf(s, leaf).fit).toBe('unknown');
});
test('expired status is never shown as current', () => {
  const live: LiveMap = { a: { status: 'AVAILABLE', checkedAt: null, expiresAt: '2026-01-01T00:05:00Z', chargers: [] } };
  expect(statusOf(live, 'a', Date.parse('2026-01-01T00:04:59Z'))).toBe('AVAILABLE');
  expect(statusOf(live, 'a', Date.parse('2026-01-01T00:05:00Z'))).toBe('UNKNOWN');
  expect(statusOf(live, 'b')).toBeNull();
});
test('filters', () => {
  const all = [st('fast', ['CCS2'], { currents: ['DC'], maxPowerKw: 60 }), st('slow', ['Type 2'], { currents: ['AC'], maxPowerKw: 7 }), st('blank', [])];
  const car = { id: '', name: 'BYD', plugs: byd, rangeKm: null };
  const ids = (f: object, c: typeof car | null = null) => filterStations(all, { ...NO_FILTERS, ...f }, c, {}).list.map(s => s.id);
  expect(ids({})).toEqual(['fast', 'slow', 'blank']);
  expect(ids({ current: 'DC' })).toEqual(['fast']);
  expect(filterStations(all, { ...NO_FILTERS, minKw: 40 }, null, {}).hidden).toBe(1);
  expect(ids({}, { ...car, plugs: leaf })).toEqual(['slow', 'blank']);
  expect(ids({ showUnknownPlugs: false }, car)).toEqual(['fast', 'slow']);
  expect(ids({ showUnknownPlugs: false }, { ...car, plugs: [] })).toHaveLength(3);
  expect(ids({ availableOnly: true })).toEqual([]);
  expect(ids({ hiddenBrands: ['Unknown brand'] })).toEqual([]);
});
test('one report is a hint, two people make a warning, and live status wins', () => {
  const r = (people: number, problem = true, kind: ReportSummary['kind'] = 'BROKEN'): ReportSummary => ({ problem, kind, people, at: '2026-01-01T00:00:00Z' });
  expect([r(1), r(2), r(2, true, 'GONE'), r(3, true, 'BLOCKED'), r(3, false, 'WORKING')].map(reportText))
    .toEqual(['Problem reported', 'Reported not working', 'Reported missing', 'Reported closed', 'Reported working']);
  const now = Date.parse('2026-01-01T00:00:00Z'), live: LiveMap = { a: { status: 'AVAILABLE', checkedAt: null, expiresAt: '2026-01-01T00:05:00Z', chargers: [] } };
  expect(avoid({ a: r(1) }, {}, 'a')).toBe(false);
  expect(avoid({ a: r(2) }, {}, 'a')).toBe(true);
  expect(avoid({ a: r(2) }, live, 'a', now)).toBe(false);
  expect(avoid({ a: r(2) }, live, 'a', now + 600000)).toBe(true);
  expect(avoid({ a: r(5, false, 'WORKING') }, {}, 'a')).toBe(false);
  const ids = (f: object) => filterStations([st('a', []), st('b', []), st('c', [])], { ...NO_FILTERS, ...f }, null, {}, { a: r(2), b: r(1) }).list.map(s => s.id);
  expect(ids({})).toEqual(['a', 'b', 'c']);
  expect(ids({ hideReported: true })).toEqual(['b', 'c']);
});
test('age of a report', () => {
  const at = '2026-01-01T00:00:00Z', h = (n: number) => ageText(at, Date.parse(at) + n * 3600000);
  expect([h(-1), h(0.5), h(1), h(23), h(24), h(72)]).toEqual(['less than an hour ago', 'less than an hour ago', '1 hour ago', '23 hours ago', '1 day ago', '3 days ago']);
});
test('longest gap', () => {
  expect(longestGap([40, 10], 100)).toEqual({ gap: 60, from: 40 });
  expect(longestGap([], 80)).toEqual({ gap: 80, from: 0 });
});
test('directions and places open in the chosen map app', () => {
  const p = { lat: 7.1, lng: 80.2 };
  expect(directionsUrl(p, 'google')).toBe('https://www.google.com/maps/dir/?api=1&destination=7.1,80.2&travelmode=driving');
  expect(placeUrl(p, 'google', 'A & B')).toBe('https://www.google.com/maps/search/?api=1&query=7.1,80.2');
  expect(directionsUrl(p, 'apple')).toBe('https://maps.apple.com/?daddr=7.1,80.2&dirflg=d');
  expect(placeUrl(p, 'apple', 'A & B')).toBe('https://maps.apple.com/?ll=7.1,80.2&q=A%20%26%20B');
});
test('Google Maps is used until Apple Maps is chosen', () => {
  expect(loadMapApp()).toBe('google');
  saveMapApp('apple'); expect(loadMapApp()).toBe('apple');
  saveMapApp('google'); expect(loadMapApp()).toBe('google');
});
test('every listed car has known plugs and a source, or neither', () => {
  const known = PLUGS.map(p => p.id);
  expect(new Set(vehicles.map(v => v.id)).size).toBe(vehicles.length);
  for (const v of vehicles) {
    expect(v.plugs.every(p => known.includes(p))).toBe(true);
    expect(v.plugs.length > 0).toBe(v.url.startsWith('https://'));
  }
});
