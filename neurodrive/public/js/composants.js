// Composants partagés : icônes, dialogue, jauge, graphiques SVG (avec infobulle et vue tableau).
import { ref, computed } from './vendor/vue.esm-browser.prod.js';
import { etat } from './lib.js';

const ICONES = {
  reglages: 'M12 15.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Zm8.1-2.5.1-1-.1-1 2-1.6-2-3.4-2.4 1a8 8 0 0 0-1.7-1l-.4-2.6h-4l-.4 2.6a8 8 0 0 0-1.7 1l-2.4-1-2 3.4 2 1.6-.1 1 .1 1-2 1.6 2 3.4 2.4-1a8 8 0 0 0 1.7 1l.4 2.6h4l.4-2.6a8 8 0 0 0 1.7-1l2.4 1 2-3.4-2-1.6Z',
  coach: 'M12 3l1.8 4.6L18.5 9l-4.7 1.4L12 15l-1.8-4.6L5.5 9l4.7-1.4L12 3Zm6 11 .9 2.1 2.1.9-2.1.9L18 20l-.9-2.1L15 17l2.1-.9L18 14Z',
  micro: 'M12 14a3 3 0 0 0 3-3V6a3 3 0 1 0-6 0v5a3 3 0 0 0 3 3Zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.9V21h2v-3.1A7 7 0 0 0 19 11h-2Z',
  lecture: 'M8 5v14l11-7L8 5Z',
  pause: 'M7 5h4v14H7V5Zm6 0h4v14h-4V5Z',
  stop: 'M7 7h10v10H7V7Z',
  ok: 'M9.5 16.2 5.3 12l-1.4 1.4 5.6 5.6L20.1 8.4 18.7 7 9.5 16.2Z',
  plus: 'M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6V5Z',
  crayon: 'M4 17.2V20h2.8l8.3-8.3-2.8-2.8L4 17.2Zm13.7-7.5a.8.8 0 0 0 0-1.1l-1.8-1.8a.8.8 0 0 0-1.1 0l-1.3 1.3 2.8 2.8 1.4-1.2Z',
  poubelle: 'M7 7h10l-1 13H8L7 7Zm2-3h6l1 2h4v2H4V6h4l1-2Z',
  gauche: 'M15.4 6.6 14 5.2 7.2 12l6.8 6.8 1.4-1.4L10 12l5.4-5.4Z',
  droite: 'M8.6 17.4 10 18.8l6.8-6.8L10 5.2 8.6 6.6 14 12l-5.4 5.4Z',
  haut: 'M7.4 15.4 12 10.8l4.6 4.6L18 14l-6-6-6 6 1.4 1.4Z',
  bas: 'M7.4 8.6 12 13.2l4.6-4.6L18 10l-6 6-6-6 1.4-1.4Z',
  externe: 'M14 4h6v6h-2V7.4l-7.3 7.3-1.4-1.4L16.6 6H14V4ZM5 6h6v2H6v10h10v-5h2v6H4V6h1Z',
  haut_parleur: 'M4 9v6h4l5 4V5L8 9H4Zm12.5 3a4.5 4.5 0 0 0-2.5-4v8a4.5 4.5 0 0 0 2.5-4Z',
};

export const Icone = {
  props: { nom: String, taille: { type: Number, default: 18 } },
  setup(props) { return { d: computed(() => ICONES[props.nom] || '') }; },
  template: '<svg :width="taille" :height="taille" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path :d="d"/></svg>',
};

export const Jauge = {
  props: { valeur: Number, fine: Boolean, couleur: String },
  template: '<div class="jauge" :class="{fine}" role="progressbar" :aria-valuenow="valeur" aria-valuemin="0" aria-valuemax="100"><div :style="{width: Math.max(0, Math.min(100, valeur || 0)) + \'%\', background: couleur || null}"></div></div>',
};

/** Dialogue générique piloté par etat.dialogue (voir demander()). */
export const Dialogue = {
  setup() {
    const d = computed(() => etat.dialogue);
    const erreur = ref('');
    const fermer = (valeur) => { const x = etat.dialogue; etat.dialogue = null; erreur.value = ''; if (x) x.resolve(valeur); };
    const valider = () => {
      const x = etat.dialogue;
      for (const c of x.champs || []) if (c.requis && (x.valeurs[c.cle] === '' || x.valeurs[c.cle] === null || x.valeurs[c.cle] === undefined)) { erreur.value = `« ${c.libelle} » est obligatoire.`; return; }
      fermer(x.champs ? { ...x.valeurs } : true);
    };
    return { d, fermer, valider, erreur };
  },
  template: `
  <div v-if="d" class="voile" @mousedown.self="fermer(null)" @keydown.esc="fermer(null)">
    <div class="dialogue" :class="{large: d.large}" role="dialog" aria-modal="true" :aria-label="d.titre">
      <div class="dialogue-tete"><h2>{{ d.titre }}</h2><button class="fermer" @click="fermer(null)" aria-label="Fermer">×</button></div>
      <form class="dialogue-corps" @submit.prevent="valider">
        <p v-if="d.message" style="white-space: pre-line">{{ d.message }}</p>
        <template v-for="c in d.champs || []" :key="c.cle">
          <div v-if="c.type === 'info'" class="bandeau-info petit" style="margin-bottom:12px">{{ c.libelle }}</div>
          <label v-else-if="c.type === 'case'" class="case"><input type="checkbox" v-model="d.valeurs[c.cle]"><span>{{ c.libelle }}<div v-if="c.aide" class="aide">{{ c.aide }}</div></span></label>
          <label v-else class="champ"><span>{{ c.libelle }}<template v-if="c.requis"> *</template></span>
            <textarea v-if="c.type === 'textarea'" v-model="d.valeurs[c.cle]" :rows="c.lignes || 4" :placeholder="c.indication"></textarea>
            <select v-else-if="c.type === 'select'" v-model="d.valeurs[c.cle]">
              <option v-for="o in c.options" :key="o.valeur" :value="o.valeur">{{ o.libelle }}</option>
            </select>
            <input v-else :type="c.type || 'text'" v-model="d.valeurs[c.cle]" :placeholder="c.indication" :min="c.min" :max="c.max" :step="c.pas">
            <div v-if="c.aide" class="aide">{{ c.aide }}</div>
          </label>
        </template>
        <div v-if="erreur" class="bandeau-info erreur petit">{{ erreur }}</div>
        <button type="submit" class="cache"></button>
      </form>
      <div class="dialogue-pied">
        <button class="btn" @click="fermer(null)">{{ d.annuler || 'Annuler' }}</button>
        <button class="btn" :class="d.danger ? 'danger' : 'principal'" @click="valider">{{ d.bouton || 'Valider' }}</button>
      </div>
    </div>
  </div>`,
};

/** Barre à sommet arrondi (4 px) ancrée sur la ligne de base. */
function barreVerticale(x, y, l, h, r = 4) {
  if (h <= 0) return '';
  const rr = Math.min(r, h, l / 2);
  return `M${x},${y + h} V${y + rr} Q${x},${y} ${x + rr},${y} H${x + l - rr} Q${x + l},${y} ${x + l},${y + rr} V${y + h} Z`;
}
function barreHorizontale(x, y, l, h, r = 4) {
  if (l <= 0) return '';
  const rr = Math.min(r, l, h / 2);
  return `M${x},${y} H${x + l - rr} Q${x + l},${y} ${x + l},${y + rr} V${y + h - rr} Q${x + l},${y + h} ${x + l - rr},${y + h} H${x} Z`;
}
function echelle(max) {
  if (max <= 0) return { max: 10, pas: [0, 5, 10] };
  const brut = max / 4;
  const p = 10 ** Math.floor(Math.log10(brut));
  const pas = [1, 2, 2.5, 5, 10].map((k) => k * p).find((k) => k >= brut);
  const haut = Math.ceil(max / pas) * pas;
  const graduations = [];
  for (let v = 0; v <= haut + 1e-9; v += pas) graduations.push(Math.round(v * 100) / 100);
  return { max: haut, pas: graduations };
}

/**
 * Série unique en colonnes (minutes par semaine, par jour…). donnees : [{ libelle, valeur, detail?, accent? }]
 */
export const GraphiqueColonnes = {
  props: { donnees: Array, unite: { type: String, default: 'min' }, hauteur: { type: Number, default: 200 }, titre: String, formatValeur: Function },
  setup(props) {
    const survol = ref(null);
    const tableau = ref(false);
    const L = 640;
    const marge = { g: 40, d: 8, h: 12, b: 28 };
    const geo = computed(() => {
      const n = props.donnees.length || 1;
      const ech = echelle(Math.max(0, ...props.donnees.map((d) => d.valeur || 0)));
      const largeurPlot = L - marge.g - marge.d;
      const hp = props.hauteur - marge.h - marge.b;
      const pasX = largeurPlot / n;
      const lb = Math.min(24, pasX * 0.6);
      const barres = props.donnees.map((d, i) => {
        const h = (Math.max(0, d.valeur || 0) / ech.max) * hp;
        const x = marge.g + i * pasX + (pasX - lb) / 2;
        return { ...d, x, cx: x + lb / 2, y: marge.h + hp - h, h, l: lb, zone: { x: marge.g + i * pasX, l: pasX }, chemin: barreVerticale(x, marge.h + hp - h, lb, h) };
      });
      const grille = ech.pas.map((v) => ({ v, y: marge.h + hp - (v / ech.max) * hp }));
      return { barres, grille, base: marge.h + hp };
    });
    const f = (v) => (props.formatValeur ? props.formatValeur(v) : `${Math.round(v)} ${props.unite}`);
    return { survol, tableau, geo, L, marge, f };
  },
  template: `
  <div class="graphique">
    <div class="ligne entre" style="margin-bottom:6px"><div class="etiquette" style="margin:0">{{ titre }}</div><button class="btn discret petit bascule-table" @click="tableau = !tableau">{{ tableau ? 'Voir le graphique' : 'Voir le tableau' }}</button></div>
    <table v-if="tableau" class="tableau"><thead><tr><th>Période</th><th class="num">Valeur</th></tr></thead>
      <tbody><tr v-for="d in donnees" :key="d.libelle"><td>{{ d.detail || d.libelle }}</td><td class="num">{{ f(d.valeur) }}</td></tr></tbody></table>
    <svg v-else :viewBox="'0 0 ' + L + ' ' + hauteur" role="img" :aria-label="titre" @mouseleave="survol = null">
      <g v-for="g in geo.grille" :key="g.v"><line class="grille-ligne" :x1="marge.g" :x2="L - marge.d" :y1="g.y" :y2="g.y"/><text class="axe-texte" :x="marge.g - 6" :y="g.y + 4" text-anchor="end">{{ g.v }}</text></g>
      <g v-for="(b, i) in geo.barres" :key="i">
        <rect class="zone-survol" :x="b.zone.x" :y="0" :width="b.zone.l" :height="geo.base" @mouseenter="survol = b"/>
        <path class="marque" :d="b.chemin" :fill="b.accent ? '#0f7c7e' : '#5fa7a8'" @mouseenter="survol = b"/>
        <text class="axe-texte" :x="b.cx" :y="geo.base + 18" text-anchor="middle">{{ b.libelle }}</text>
      </g>
    </svg>
    <div v-if="survol && !tableau" class="infobulle" :style="{left: (survol.cx / L * 100) + '%', top: (survol.y / hauteur * 100) + '%'}"><strong>{{ survol.detail || survol.libelle }}</strong> · {{ f(survol.valeur) }}</div>
  </div>`,
};

/**
 * Deux séries en barres horizontales groupées : contenu consulté (exposition) et compétence évaluée (maîtrise).
 * donnees : [{ libelle, a, b }] en pourcentage.
 */
export const GraphiqueComparaison = {
  props: { donnees: Array, serieA: { type: String, default: 'Contenu consulté' }, serieB: { type: String, default: 'Compétence évaluée' }, titre: String },
  setup(props) {
    const survol = ref(null);
    const tableau = ref(false);
    const L = 640;
    const marge = { g: 176, d: 16, h: 8, b: 26 };
    const hauteurBarre = 11;
    const ecart = 2;
    const pasY = hauteurBarre * 2 + ecart + 14;
    const H = computed(() => marge.h + props.donnees.length * pasY + marge.b);
    const geo = computed(() => {
      const lp = L - marge.g - marge.d;
      const lignes = props.donnees.map((d, i) => {
        const y = marge.h + i * pasY;
        const la = (Math.max(0, Math.min(100, d.a || 0)) / 100) * lp;
        const lb = (Math.max(0, Math.min(100, d.b || 0)) / 100) * lp;
        return { ...d, y, cy: y + hauteurBarre + ecart / 2, cheminA: barreHorizontale(marge.g, y, la, hauteurBarre), cheminB: barreHorizontale(marge.g, y + hauteurBarre + ecart, lb, hauteurBarre), xFin: marge.g + Math.max(la, lb) };
      });
      const grille = [0, 25, 50, 75, 100].map((v) => ({ v, x: marge.g + (v / 100) * lp }));
      return { lignes, grille, bas: marge.h + props.donnees.length * pasY };
    });
    return { survol, tableau, geo, L, H, marge };
  },
  template: `
  <div class="graphique">
    <div class="ligne entre" style="margin-bottom:4px"><div class="etiquette" style="margin:0">{{ titre }}</div><button class="btn discret petit bascule-table" @click="tableau = !tableau">{{ tableau ? 'Voir le graphique' : 'Voir le tableau' }}</button></div>
    <div class="legende"><span><i style="background:#1b6f9e"></i>{{ serieA }}</span><span><i style="background:#e8833a"></i>{{ serieB }}</span></div>
    <table v-if="tableau" class="tableau"><thead><tr><th>Domaine</th><th class="num">{{ serieA }}</th><th class="num">{{ serieB }}</th></tr></thead>
      <tbody><tr v-for="d in donnees" :key="d.libelle"><td>{{ d.libelle }}</td><td class="num">{{ d.a }} %</td><td class="num">{{ d.b }} %</td></tr></tbody></table>
    <svg v-else :viewBox="'0 0 ' + L + ' ' + H" role="img" :aria-label="titre" @mouseleave="survol = null">
      <g v-for="g in geo.grille" :key="g.v"><line class="grille-ligne" :x1="g.x" :x2="g.x" :y1="marge.h - 4" :y2="geo.bas"/><text class="axe-texte" :x="g.x" :y="geo.bas + 16" text-anchor="middle">{{ g.v }} %</text></g>
      <g v-for="(l, i) in geo.lignes" :key="i" @mouseenter="survol = l">
        <rect class="zone-survol" :x="0" :y="l.y - 6" :width="L" :height="34"/>
        <text class="axe-texte" :x="marge.g - 10" :y="l.cy + 4" text-anchor="end" style="font-size:12.5px; fill:#1f2a30">{{ l.libelle }}</text>
        <path class="marque" :d="l.cheminA" fill="#1b6f9e"/>
        <path class="marque" :d="l.cheminB" fill="#e8833a"/>
      </g>
    </svg>
    <div v-if="survol && !tableau" class="infobulle" :style="{left: Math.min(80, Math.max(20, survol.xFin / L * 100)) + '%', top: (survol.y / H * 100) + '%'}"><strong>{{ survol.libelle }}</strong> · {{ serieA }} {{ survol.a }} % · {{ serieB }} {{ survol.b }} %</div>
  </div>`,
};

/** Anneau de progression du minuteur. */
export const Anneau = {
  props: { fraction: Number, couleur: { type: String, default: '#0f7c7e' } },
  setup(props) {
    const r = 116;
    const c = 2 * Math.PI * r;
    const dash = computed(() => `${Math.max(0, Math.min(1, props.fraction || 0)) * c} ${c}`);
    return { r, dash };
  },
  template: '<svg viewBox="0 0 260 260"><circle cx="130" cy="130" :r="r" fill="none" stroke="#e6ecee" stroke-width="10"/><circle cx="130" cy="130" :r="r" fill="none" :stroke="couleur" stroke-width="10" stroke-linecap="round" :stroke-dasharray="dash"/></svg>',
};
