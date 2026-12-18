// Actions transverses : démarrer une session, appliquer une réponse à un obstacle, pause choisie.
import { post, get, agir, aller, toast, demander, parler, aujourdhui, ajouterJours, etat } from './lib.js';

/** Démarre une session puis affiche l'écran Focus. */
export async function demarrerSession(opts = {}) {
  try {
    const r = await post('/api/sessions', { origine: 'accueil', ...opts });
    if (r.coach && r.coach.texte) parler(r.coach.texte);
    etat.general = await get('/api/etat');
    aller(opts.revision ? '/revisions?session=1' : '/focus');
    return r;
  } catch (e) {
    if (e.status === 409) { toast('Une session est déjà en cours : la voici.'); aller('/focus'); return null; }
    toast(e.message, 'erreur', 7000);
    return null;
  }
}

/** Pause choisie (congés, maladie, surcharge) : suspend rappels et anti-abandon sans rien perdre. */
export async function pauseChoisie() {
  const v = await demander({
    titre: 'Faire une pause choisie',
    message: 'Pendant une pause, NeuroDrive suspend les rappels et le suivi d’interruption. Rien n’est perdu, rien n’est à rattraper.',
    champs: [
      { cle: 'debut', libelle: 'Du', type: 'date', valeur: aujourdhui(), requis: true },
      { cle: 'fin', libelle: 'Au', type: 'date', valeur: ajouterJours(aujourdhui(), 6), requis: true },
      { cle: 'motif', libelle: 'Motif (facultatif)', type: 'select', valeur: 'Pause choisie', options: ['Pause choisie', 'Congés', 'Charge de travail', 'Santé', 'Événement personnel'].map((x) => ({ valeur: x, libelle: x })) },
    ],
    bouton: 'Programmer la pause',
  });
  if (!v) return null;
  return agir(() => post('/api/planning/pauses', v), 'Pause programmée. Prenez soin de vous.');
}

/** Applique une action proposée en réponse à un obstacle (SF12) ou à une interruption (SF17). */
export async function executerAction(a, contexte = {}) {
  if (!a) return null;
  if (a.type === 'session') {
    return demarrerSession({ mode: a.mode || 'activation', chapitreId: a.chapitreId, labId: a.labId, sansEvaluation: !!a.sansEvaluation, origine: contexte.origine || 'blocage', activationId: contexte.activationId, travailMin: a.travailMin });
  }
  if (a.type === 'vue') { aller(a.vue); return null; }
  if (a.type === 'reporter') {
    if (contexte.activationId) return agir(() => post(`/api/activation/${contexte.activationId}/reporter`, { minutes: a.minutes || 60 }), (r) => r.message);
    return agir(() => post('/api/journal/executer', { intention: 'rappel', parametres: { quand: new Date(Date.now() + (a.minutes || 60) * 60000).toISOString(), texte: 'Reprendre la formation' } }), 'Rappel programmé.');
  }
  if (a.type === 'alleger') return agir(() => post('/api/planning/alleger', { jours: 7 }), 'Le planning des 7 prochains jours est allégé de moitié.');
  if (a.type === 'pause') return pauseChoisie();
  if (a.type === 'obstacle') { aller('/bloque?cause=1'); return null; }
  if (a.type === 'expliquer') {
    const r = await agir(() => post('/api/cartographie/expliquer', { serviceId: a.service || undefined }));
    if (r) {
      const corps = [r.texte, ...(r.points || []).map((p) => `• ${p.question}\n   ${p.reponse}${p.aVerifier ? ' (à vérifier)' : ''}`), r.avertissement || '', `Documentation officielle : ${r.docUrl}`].filter(Boolean).join('\n\n');
      await demander({ titre: r.service ? `Notions clés — ${r.service}` : 'Notions clés', message: corps, bouton: 'Merci', large: true });
    }
    return r;
  }
  return null;
}
