// Espaces de travail : chaque rôle retrouve ses dossiers, avis, demandes et actions.
import { ref, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, fmt, etat, aller } from '../lib.js';
import { Vide } from '../components/ui.js';

export const VueEspace = {
  components: { Vide },
  setup() {
    const d = ref(null);
    onMounted(async () => { d.value = await get('/api/espace'); etat.compteurEspace = d.value.total; });
    return { d, fmt, etat, aller };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Mon travail</h1>
      <div class="sous-titre">{{ etat.session.utilisateur.nom }} — {{ etat.session.utilisateur.libellesRoles.join(', ') }}. Chaque ligne indique le projet, la prochaine action, son échéance et la personne attendue.</div></div></div>
    <div v-if="d && !d.sections.length" class="carte"><Vide texte="Rien à traiter pour le moment."/></div>
    <div v-for="s in (d ? d.sections : [])" :key="s.cle" class="carte">
      <div class="carte-entete"><h2>{{ s.titre }} <span class="badge plat">{{ s.items.length }}</span></h2><span class="muted petit">{{ s.description }}</span></div>
      <div class="tableau-conteneur"><table class="tableau">
        <thead><tr><th style="width:22%">Projet</th><th>Objet</th><th style="width:28%">Prochaine action</th><th class="etroit">Échéance</th><th style="width:15%">Personne attendue</th></tr></thead>
        <tbody><tr v-for="(i, k) in s.items" :key="k" class="cliquable" :class="{ retard: i.enRetard }" @click="aller(i.lien)">
          <td><template v-if="i.projet"><span class="etiquette">{{ i.projet.id }}</span><br>{{ i.projet.intitule }}</template><span v-else class="muted">—</span></td>
          <td>{{ i.objet }}</td>
          <td class="gras">{{ i.prochaineAction }}</td>
          <td class="nowrap"><template v-if="i.echeance">{{ fmt.date(i.echeance) }}<div class="petit" :class="i.enRetard ? 'drapeau' : 'muted'">{{ fmt.relatif(i.echeance) }}</div></template><span v-else class="muted">—</span></td>
          <td>{{ i.attendu }}</td></tr></tbody></table></div>
    </div>
  </div>`,
};
