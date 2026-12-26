import { SEEN } from './Account';

const Out = ({ href, children }: { href: string; children: string }) => <a href={href} target="_blank" rel="noopener">{children}</a>;

/** One line for the sign-in page and the end of the charger list. */
export const Credit = () => <>Project by <Out href="https://www.eesara.com">Eesara Megasooriya</Out></>;

export default function About({ count, tracked }: { count: number; tracked: boolean }) {
  return (
    <div className="form about">
      <p>One map of electric car chargers in Sri Lanka, whichever company runs them.</p>
      <h3>Who made it</h3>
      <p>Project by <b>Eesara Megasooriya</b><br /><Out href="https://www.eesara.com">www.eesara.com</Out></p>
      <p className="muted">This is an independent educational project. It is free to use and is not connected with any charging company.</p>
      <h3>Before you drive</h3>
      <p>{count > 0 && `The map has ${count} locations. `}Live status is available for VOLT Charge only. Details can be wrong or out of date, so check with the operator before you depend on a charger.</p>
      <p>Reports from drivers are their own words and are not checked first. One report shows “Problem reported”. Two or more people make it a red warning, and a newer “Working” report clears it. Reports stop counting after 30 days.</p>
      <h3>Where the information comes from</h3>
      <ul>
        <li>Chargers: the operators’ own websites, PUCSL, <Out href="https://openchargemap.org">Open Charge Map</Out> (CC BY 4.0) and <Out href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</Out> (ODbL). Each charger shows its source.</li>
        <li>Do you run a charger shown here? To correct or remove it, contact me through <Out href="https://www.eesara.com">www.eesara.com</Out>.</li>
        <li>Map: OpenFreeMap, © OpenMapTiles, data from OpenStreetMap.</li>
        <li>Place search: Photon. Places nearby: Overpass. Routes: OSRM by FOSSGIS.</li>
        <li>Directions open in Google Maps or Apple Maps, whichever you choose.</li>
      </ul>
      <h3>Your privacy</h3>
      <p>{tracked && SEEN + ' '}Place names you type, and the start and end of a trip, are sent to the map services above. No account is needed. Your car and map choice are saved only in this browser.</p>
      <p>If you send a report, everyone can read it. It is stored with scrambled codes made from your internet address and browser, only to stop misuse, and deleted after 6 months. You can delete it yourself from the same browser.</p>
      <h3>Copyright</h3>
      <p>© 2026 Eesara Megasooriya. All rights reserved. The app, its name and its logo may not be copied, reused or republished without written permission.</p>
    </div>
  );
}
