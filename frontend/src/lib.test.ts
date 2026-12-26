import { expect, test } from 'vitest';
import { directionsUrl, placeUrl, filterStations, fitOf, longestGap, NO_FILTERS, PLUGS, statusOf, type LiveMap, type Station } from './lib';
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
test('longest gap', () => {
  expect(longestGap([40, 10], 100)).toEqual({ gap: 60, from: 40 });
  expect(longestGap([], 80)).toEqual({ gap: 80, from: 0 });
});
test('directions and places open in Google Maps on every device', () => {
  const p = { lat: 7.1, lng: 80.2 };
  expect(directionsUrl(p)).toBe('https://www.google.com/maps/dir/?api=1&destination=7.1,80.2&travelmode=driving');
  expect(placeUrl(p)).toBe('https://www.google.com/maps/search/?api=1&query=7.1,80.2');
});
test('every listed car has known plugs and a source, or neither', () => {
  const known = PLUGS.map(p => p.id);
  expect(new Set(vehicles.map(v => v.id)).size).toBe(vehicles.length);
  for (const v of vehicles) {
    expect(v.plugs.every(p => known.includes(p))).toBe(true);
    expect(v.plugs.length > 0).toBe(v.url.startsWith('https://'));
  }
});
