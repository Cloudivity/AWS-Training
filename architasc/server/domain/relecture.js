'use strict';
/**
 * Chapitre 2 (étapes 3 à 5) et chapitre 4 (formulaire Relecture) :
 * registre des remarques, avis des relecteurs, contrôle avant présentation en TASC.
 */
const { err, assert, isBlank, addDays } = require('../core/util');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });

/** Date de la dernière décision de validation : un nouveau cycle commence après elle. */
function debutCycle(app, dat) {
  const decs = app.store.filter('decisions', (d) => d.datId === dat.id && d.issue !== 'NON_VALIDE').map((d) => d.date).sort();
  return decs.length ? decs[decs.length - 1] : '';
}

function preTascTenue(app, dat) {
  const depuis = debutCycle(app, dat);
  return app.store.filter('demandes', (d) => d.datId === dat.id && d.typeComite === 'PRE_TASC' && d.statut === 'EXAMINEE' && (d.dateEffective || '') >= depuis)
    .sort((a, b) => (a.dateEffective || '').localeCompare(b.dateEffective || '')).pop() || null;
}

function dernierePreTasc(app, dat) {
  return app.store.filter('demandes', (d) => d.datId === dat.id && d.typeComite === 'PRE_TASC' && !['BROUILLON', 'A_ENVOYER', 'ANNULEE'].includes(d.statut))
    .sort((a, b) => (a._cree || '').localeCompare(b._cree || '')).pop() || null;
}

function avisVue(app, a) {
  return {
    id: a.id, demandeId: a.demandeId, relecteur: P.personneVue(app, a.relecteurId), relecteurId: a.relecteurId, roleEquipe: a.roleEquipe,
    libelleRole: (R.ROLES_EQUIPE.find((r) => r.code === a.roleEquipe) || {}).libelle || 'Relecteur', statut: a.statut, libelleStatut: R.STATUTS_AVIS[a.statut],
    date: a.dateAvis || null, commentaire: a.commentaire || '', attenduDepuis: a._cree,
  };
}

/**
 * Contrôle avant passage en TASC (étape 5) : version candidate, avis attendus,
 * remarques restantes. Par défaut, une remarque bloquante ouverte empêche la présentation.
 */
function controlePresentation(app, dat, versionId) {
  const s = app.store;
  const p = app.params;
  const parc = p.parcours[dat.type];
  const projet = s.get('projets', dat.projetId);
  const motifs = [];
  if (dat.avancement < parc.seuilTasc) {
    motifs.push({ code: 'SEUIL', niveau: 'BLOQUANT', message: `Avancement déclaré ${dat.avancement} % inférieur au seuil de ${parc.seuilTasc} % requis pour la TASC.` });
  }
  if (parc.preTascObligatoire && !preTascTenue(app, dat)) {
    motifs.push({ code: 'PRE_TASC', niveau: 'BLOQUANT', message: `Aucune Pré-TASC tenue pour ce cycle : elle est obligatoire dans le parcours ${P.libType(app, dat.type)}.` });
  }
  const remarques = s.filter('remarques', (r) => r.datId === dat.id && R.REMARQUES_OUVERTES.includes(r.statut));
  const bloquantes = remarques.filter((r) => r.bloquant);
  if (bloquantes.length) {
    motifs.push({
      code: 'REMARQUE_BLOQUANTE', niveau: p.regleRemarqueBloquante === 'EMPECHE' ? 'BLOQUANT' : 'AVERTISSEMENT',
      message: `${bloquantes.length} remarque(s) bloquante(s) non soldée(s) : ${bloquantes.map((r) => r.id).join(', ')}. Elles doivent être acceptées par leur auteur ou écartées par un arbitrage motivé.`,
      ids: bloquantes.map((r) => r.id),
    });
  }
  if (remarques.length > bloquantes.length) {
    motifs.push({ code: 'REMARQUES', niveau: 'AVERTISSEMENT', message: `${remarques.length - bloquantes.length} remarque(s) non bloquante(s) encore ouverte(s).` });
  }
  const pre = dernierePreTasc(app, dat);
  const avis = pre ? s.filter('avis', (a) => a.demandeId === pre.id).map((a) => avisVue(app, a)) : [];
  for (const a of avis.filter((x) => x.statut === 'ATTENDU')) {
    const obligatoire = (p.avisObligatoires || []).includes(a.roleEquipe);
    motifs.push({ code: 'AVIS', niveau: obligatoire ? 'BLOQUANT' : 'AVERTISSEMENT', message: `${obligatoire ? 'Avis obligatoire non rendu' : 'Absence de réponse'} : ${a.libelleRole} (${a.relecteur ? a.relecteur.nom : '?'}).` });
  }
  const version = versionId ? s.get('versions', versionId) : null;
  if (version && version.ecartSource) {
    motifs.push({ code: 'ECART_SOURCE', niveau: 'BLOQUANT', message: `La source de ${version.numero} a changé depuis la soumission : substitution explicite ou maintien motivé requis.` });
  }
  const fiches = s.filter('fiches', (f) => f.projetId === dat.projetId && (!f.datsCouverts || !f.datsCouverts.length || f.datsCouverts.includes(dat.id)));
  for (const f of fiches) {
    if (!['TERMINEE', 'NON_APPLICABLE'].includes(f.statut)) motifs.push({ code: 'FICHE', niveau: 'AVERTISSEMENT', message: `Fiche ${R.TYPES_FICHE[f.type]} : ${R.STATUTS_FICHE[f.statut]}.` });
    if (f.type === 'DPO' && p.referenceDpoExigee && f.statut !== 'NON_APPLICABLE' && f.data && f.data.applicabilite !== 'NON' && !f.data.referenceDpo) {
      motifs.push({ code: 'DPO_REF', niveau: 'AVERTISSEMENT', message: 'Fiche DPO : en attente de référence.' });
    }
  }
  return {
    ok: !motifs.some((m) => m.niveau === 'BLOQUANT'),
    regle: p.regleRemarqueBloquante,
    version: version ? { id: version.id, numero: version.numero, statut: version.statut, lienSource: version.lienSource, document: P.documentVue(app, version.documentId) } : null,
    motifs,
    avis,
    remarquesRestantes: remarques.map((r) => ({ id: r.id, domaine: r.domaine, texte: r.texte, bloquant: r.bloquant, statut: r.statut, libelleStatut: R.STATUTS_REMARQUE[r.statut], auteur: app.nom(r.auteurId) })),
    projet: projet ? projet.id : null,
  };
}

/** Ce qui empêche le prochain passage en comité. */
function obstaclesDat(app, dat) {
  const s = app.store;
  if (['VALIDE', 'VALIDE_RESERVE'].includes(dat.etape)) {
    const out = [];
    const res = s.filter('reserves', (r) => r.datId === dat.id && r.statut !== 'LEVEE');
    if (res.length) out.push({ code: 'RESERVES', niveau: 'INFO', message: `${res.length} réserve(s) à lever.` });
    const pub = s.find('publications', (p) => p.datId === dat.id && p.statut === 'EN_ERREUR');
    if (pub) out.push({ code: 'PUBLICATION', niveau: 'INFO', message: `Publication du PDF en erreur : ${pub.erreur || ''}` });
    return out;
  }
  const parc = app.params.parcours[dat.type];
  const active = s.find('demandes', (d) => d.datId === dat.id && R.DEMANDES_ACTIVES.includes(d.statut));
  if (parc.preTascObligatoire && !preTascTenue(app, dat)) {
    const out = [];
    if (dat.avancement < parc.seuilPreTasc) out.push({ code: 'SEUIL', niveau: 'BLOQUANT', message: `Avancement ${dat.avancement} % : la demande de Pré-TASC exige ${parc.seuilPreTasc} %.` });
    if (active && active.ecartSource) out.push({ code: 'ECART_SOURCE', niveau: 'BLOQUANT', message: 'La source a changé depuis la soumission : substitution requise.' });
    return out;
  }
  return controlePresentation(app, dat, active ? active.versionId : dat.versionCouranteId).motifs;
}

/* --------------------------------------------------------------- Remarques */

function exigerRemarque(app, ctx, id) {
  const r = app.store.get('remarques', id);
  assert(r, err.notFound('Remarque introuvable.'));
  const { dat, projet } = P.exigerDat(app, ctx, r.datId);
  return { r, dat, projet };
}

function historiser(r, ctx, action, detail) {
  return [...(r.historique || []), { date: ctx.now.toISOString(), par: ctx.user.id, action, detail: detail || '' }];
}

function roleRelecteur(projet, userId, ctx) {
  const roles = H.rolesDansProjet(projet, userId);
  const pref = ['REFERENT_SSI', 'PAIR', 'DPO', 'SAM', 'ARCHI_ENTREPRISE', 'PRA', 'POSTE_TRAVAIL', 'CHEF_PROJET', 'RESP_SOLUTION'];
  return pref.find((r) => roles.includes(r)) || (ctx && ctx.roles.has('SSI') ? 'REFERENT_SSI' : 'PAIR');
}

function ajouterRemarque(app, ctx, demandeId, b) {
  const s = app.store;
  const demande = s.get('demandes', demandeId);
  assert(demande, err.notFound('Demande introuvable.'));
  const { dat, projet } = P.exigerDat(app, ctx, demande.datId);
  assert(H.peutRelire(ctx, projet, demande), err.forbidden('Vous ne faites pas partie des relecteurs de ce dossier.'));
  assert(['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE', 'EXAMINEE'].includes(demande.statut), err.rule('La relecture est ouverte une fois la demande envoyée et jusqu’au traitement.'));
  assert(!isBlank(b.texte), err.badRequest('Le texte de la remarque est obligatoire.'));
  assert(!isBlank(b.domaine), err.badRequest('Le domaine est obligatoire.'));
  const seance = demande.seanceId ? s.get('seances', demande.seanceId) : null;
  const rem = s.insert('remarques', {
    projetId: projet.id, datId: dat.id, demandeId, versionId: demande.versionId, auteurId: ctx.user.id, domaine: b.domaine, section: b.section || '',
    texte: b.texte.trim(), bloquant: !!b.bloquant, responsableId: b.responsableId || dat.proprietaireId,
    echeance: b.echeance || (seance ? addDays(seance.date, 15) : addDays(ctx.today, 21)), statut: 'OUVERTE', reponses: [], verification: null,
    reouvertures: [], arbitrage: null, historique: [{ date: ctx.now.toISOString(), par: ctx.user.id, action: 'CREATION', detail: '' }],
  }, meta(ctx));
  const avis = s.find('avis', (a) => a.demandeId === demandeId && a.relecteurId === ctx.user.id);
  if (avis) { if (avis.statut !== 'AVEC_REMARQUES') s.update('avis', avis.id, { statut: 'AVEC_REMARQUES', dateAvis: ctx.now.toISOString() }, meta(ctx)); }
  else s.insert('avis', { demandeId, projetId: projet.id, datId: dat.id, relecteurId: ctx.user.id, roleEquipe: roleRelecteur(projet, ctx.user.id, ctx), statut: 'AVEC_REMARQUES', dateAvis: ctx.now.toISOString(), commentaire: '' }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'remarque', entiteId: rem.id, action: 'REMARQUE', libelle: `Remarque ${rem.bloquant ? 'bloquante ' : ''}${rem.id} (${rem.domaine}) sur ${P.libType(app, dat.type)}`, apres: { texte: rem.texte, section: rem.section } });
  app.notifier(ctx, [rem.responsableId], `Nouvelle remarque ${rem.bloquant ? 'BLOQUANTE ' : ''}sur ${P.libType(app, dat.type)} (${projet.id}) : ${rem.texte.slice(0, 80)}`, `#/dats/${dat.id}?onglet=relecture`);
  return rem;
}

function modifierRemarque(app, ctx, id, b) {
  const { r } = exigerRemarque(app, ctx, id);
  assert(r.auteurId === ctx.user.id, err.forbidden('Seul l’auteur modifie sa remarque.'));
  assert(['OUVERTE', 'ROUVERTE'].includes(r.statut), err.rule('Une remarque répondue ou close ne se modifie plus.'));
  const patch = {};
  for (const c of ['texte', 'section', 'domaine', 'bloquant', 'echeance', 'responsableId']) if (b[c] !== undefined) patch[c] = c === 'bloquant' ? !!b[c] : b[c];
  patch.historique = historiser(r, ctx, 'MODIFICATION');
  return app.store.update('remarques', id, patch, { ...meta(ctx), rev: b._rev }).apres;
}

function repondre(app, ctx, id, b) {
  const { r, dat, projet } = exigerRemarque(app, ctx, id);
  assert(r.responsableId === ctx.user.id || H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte responsable répond à la remarque.'));
  assert(['OUVERTE', 'ROUVERTE'].includes(r.statut), err.rule('Cette remarque n’attend pas de réponse.'));
  assert(['CORRIGEE', 'NON_REPRISE'].includes(b.type), err.badRequest('Précisez « Corrigée » ou « Non reprise ».'));
  assert(!isBlank(b.texte), err.badRequest(b.type === 'CORRIGEE' ? 'Précisez la correction apportée.' : 'Le motif de non-reprise est obligatoire.'));
  let versionCorrigee = null;
  if (b.type === 'CORRIGEE') {
    versionCorrigee = app.store.get('versions', b.versionCorrigeeId);
    assert(versionCorrigee && versionCorrigee.datId === dat.id, err.badRequest('Rattachez la version corrigée du DAT.'));
  }
  const reponse = { type: b.type, texte: b.texte.trim(), versionCorrigeeId: versionCorrigee ? versionCorrigee.id : null, versionCorrigee: versionCorrigee ? versionCorrigee.numero : null, par: ctx.user.id, date: ctx.now.toISOString() };
  const { apres } = app.store.update('remarques', id, { statut: 'REPONDUE', reponses: [...(r.reponses || []), reponse], historique: historiser(r, ctx, 'REPONSE', `${b.type === 'CORRIGEE' ? 'Corrigée' : 'Non reprise'}${versionCorrigee ? ' en ' + versionCorrigee.numero : ''}`) }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'remarque', entiteId: id, action: 'REPONSE', libelle: `Réponse à ${id} : ${b.type === 'CORRIGEE' ? 'corrigée' : 'non reprise'}${versionCorrigee ? ' (' + versionCorrigee.numero + ')' : ''}`, apres: reponse });
  app.notifier(ctx, [r.auteurId], `Réponse à votre remarque ${id} (${projet.id}) — à vérifier`, `#/dats/${dat.id}?onglet=relecture`);
  return apres;
}

function accepter(app, ctx, id, b) {
  const { r, dat, projet } = exigerRemarque(app, ctx, id);
  assert(r.auteurId === ctx.user.id || H.has(ctx, 'RESP_DEPT'), err.forbidden('Seul l’auteur de la remarque accepte la réponse.'));
  assert(r.statut === 'REPONDUE', err.rule('La remarque doit avoir reçu une réponse.'));
  const verification = { resultat: 'ACCEPTEE', par: ctx.user.id, date: ctx.now.toISOString(), commentaire: b.commentaire || '' };
  const { apres } = app.store.update('remarques', id, { statut: 'ACCEPTEE', verification, historique: historiser(r, ctx, 'ACCEPTATION', b.commentaire) }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'remarque', entiteId: id, action: 'ACCEPTATION', libelle: `Réponse acceptée pour ${id}`, avant: { statut: r.statut }, apres: { statut: 'ACCEPTEE' } });
  app.notifier(ctx, [r.responsableId], `Remarque ${id} close : réponse acceptée`, `#/dats/${dat.id}?onglet=relecture`);
  return apres;
}

function rouvrir(app, ctx, id, b) {
  const { r, dat, projet } = exigerRemarque(app, ctx, id);
  assert(r.auteurId === ctx.user.id || H.has(ctx, 'RESP_DEPT'), err.forbidden('Seul l’auteur rouvre sa remarque.'));
  assert(['REPONDUE', 'ACCEPTEE'].includes(r.statut), err.rule('Seule une remarque répondue ou acceptée peut être rouverte.'));
  assert(!isBlank(b.commentaire), err.badRequest('Expliquez pourquoi le point est rouvert.'));
  const reouvertures = [...(r.reouvertures || []), { date: ctx.now.toISOString(), par: ctx.user.id, commentaire: b.commentaire }];
  const { apres } = app.store.update('remarques', id, { statut: 'ROUVERTE', reouvertures, historique: historiser(r, ctx, 'REOUVERTURE', b.commentaire) }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'remarque', entiteId: id, action: 'REOUVERTURE', libelle: `Remarque ${id} rouverte`, avant: { statut: r.statut }, apres: { statut: 'ROUVERTE', commentaire: b.commentaire } });
  app.notifier(ctx, [r.responsableId], `Remarque ${id} rouverte : ${b.commentaire.slice(0, 80)}`, `#/dats/${dat.id}?onglet=relecture`);
  return apres;
}

function ecarter(app, ctx, id, b) {
  const { r, dat, projet } = exigerRemarque(app, ctx, id);
  assert(H.peutArbitrer(ctx), err.forbidden('Seuls la présidence et le responsable de département arbitrent une remarque.'));
  assert(R.REMARQUES_OUVERTES.includes(r.statut), err.rule('La remarque est déjà close.'));
  assert(!isBlank(b.motif), err.badRequest("L'arbitrage doit être motivé."));
  const arbitrage = { motif: b.motif.trim(), par: ctx.user.id, role: [...ctx.roles].filter((x) => ['PRESIDENCE', 'RESP_DEPT'].includes(x)).join(', '), date: ctx.now.toISOString() };
  const { apres } = app.store.update('remarques', id, { statut: 'ECARTEE', arbitrage, historique: historiser(r, ctx, 'ARBITRAGE', b.motif) }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'remarque', entiteId: id, action: 'ARBITRAGE', libelle: `Remarque ${id} écartée par arbitrage`, avant: { statut: r.statut }, apres: arbitrage, sensible: true });
  app.notifier(ctx, [r.auteurId, r.responsableId], `Remarque ${id} écartée par arbitrage : ${b.motif.slice(0, 80)}`, `#/dats/${dat.id}?onglet=relecture`);
  return apres;
}

function rendreAvis(app, ctx, demandeId, b) {
  const s = app.store;
  const demande = s.get('demandes', demandeId);
  assert(demande, err.notFound('Demande introuvable.'));
  const { dat, projet } = P.exigerDat(app, ctx, demande.datId);
  assert(H.peutRelire(ctx, projet, demande), err.forbidden('Vous ne faites pas partie des relecteurs.'));
  const avis = s.find('avis', (a) => a.demandeId === demandeId && a.relecteurId === ctx.user.id);
  const mesRemarques = s.filter('remarques', (r) => r.demandeId === demandeId && r.auteurId === ctx.user.id);
  assert(!mesRemarques.length, err.rule('Vous avez déjà saisi des remarques : votre avis est « Avec remarques ».'));
  const patch = { statut: 'SANS_REMARQUE', dateAvis: ctx.now.toISOString(), commentaire: b.commentaire || '' };
  let rec;
  if (avis) rec = s.update('avis', avis.id, patch, meta(ctx)).apres;
  else rec = s.insert('avis', { demandeId, projetId: projet.id, datId: dat.id, relecteurId: ctx.user.id, roleEquipe: roleRelecteur(projet, ctx.user.id, ctx), ...patch }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'avis', entiteId: rec.id, action: 'AVIS', libelle: `Avis « Sans remarque » de ${app.nom(ctx.user.id)}`, apres: patch });
  return rec;
}

function vueRemarque(app, ctx, r, projet, dat) {
  const v = app.store.get('versions', r.versionId);
  const estAuteur = r.auteurId === ctx.user.id;
  const pilote = H.peutPiloterDat(ctx, projet, dat);
  return {
    id: r.id, domaine: r.domaine, section: r.section, texte: r.texte, bloquant: r.bloquant, statut: r.statut, libelleStatut: R.STATUTS_REMARQUE[r.statut],
    auteur: app.nom(r.auteurId), auteurId: r.auteurId, responsable: app.nom(r.responsableId), responsableId: r.responsableId, echeance: r.echeance,
    version: v ? v.numero : null, versionId: r.versionId, demandeId: r.demandeId, reponses: (r.reponses || []).map((x) => ({ ...x, parNom: app.nom(x.par) })),
    verification: r.verification ? { ...r.verification, parNom: app.nom(r.verification.par) } : null,
    reouvertures: (r.reouvertures || []).map((x) => ({ ...x, parNom: app.nom(x.par) })), arbitrage: r.arbitrage ? { ...r.arbitrage, parNom: app.nom(r.arbitrage.par) } : null,
    historique: (r.historique || []).map((x) => ({ ...x, parNom: app.nom(x.par) })), creeLe: r._cree, enRetard: !!(r.echeance && r.echeance < ctx.today && R.REMARQUES_OUVERTES.includes(r.statut)), _rev: r._rev,
    droits: {
      modifier: estAuteur && ['OUVERTE', 'ROUVERTE'].includes(r.statut),
      repondre: (r.responsableId === ctx.user.id || pilote) && ['OUVERTE', 'ROUVERTE'].includes(r.statut),
      accepter: (estAuteur || H.has(ctx, 'RESP_DEPT')) && r.statut === 'REPONDUE',
      rouvrir: (estAuteur || H.has(ctx, 'RESP_DEPT')) && ['REPONDUE', 'ACCEPTEE'].includes(r.statut),
      ecarter: H.peutArbitrer(ctx) && R.REMARQUES_OUVERTES.includes(r.statut),
    },
  };
}

/** Registre de relecture d'un DAT (remplace la fiche Excel de relecture). */
function registre(app, ctx, datId, q = {}) {
  const s = app.store;
  const { dat, projet } = P.exigerDat(app, ctx, datId);
  let rems = s.filter('remarques', (r) => r.datId === datId);
  const synthese = {};
  for (const r of rems) {
    const k = r.domaine;
    synthese[k] = synthese[k] || { domaine: k, total: 0, ouvertes: 0, bloquantesOuvertes: 0, closes: 0 };
    synthese[k].total++;
    if (R.REMARQUES_OUVERTES.includes(r.statut)) { synthese[k].ouvertes++; if (r.bloquant) synthese[k].bloquantesOuvertes++; } else synthese[k].closes++;
  }
  if (q.domaine) rems = rems.filter((r) => r.domaine === q.domaine);
  if (q.statut === 'OUVERTES') rems = rems.filter((r) => R.REMARQUES_OUVERTES.includes(r.statut));
  else if (q.statut) rems = rems.filter((r) => r.statut === q.statut);
  if (q.version) rems = rems.filter((r) => r.versionId === q.version);
  const demandes = s.filter('demandes', (d) => d.datId === datId && d.typeComite === 'PRE_TASC' && !['BROUILLON', 'A_ENVOYER'].includes(d.statut)).sort((a, b) => (b._cree || '').localeCompare(a._cree || ''));
  return {
    remarques: rems.sort((a, b) => a.id.localeCompare(b.id)).map((r) => vueRemarque(app, ctx, r, projet, dat)),
    synthese: Object.values(synthese),
    totaux: {
      total: s.filter('remarques', (r) => r.datId === datId).length,
      ouvertes: s.filter('remarques', (r) => r.datId === datId && R.REMARQUES_OUVERTES.includes(r.statut)).length,
      bloquantesOuvertes: s.filter('remarques', (r) => r.datId === datId && r.bloquant && R.REMARQUES_OUVERTES.includes(r.statut)).length,
    },
    revues: demandes.map((d) => {
      const v = s.get('versions', d.versionId);
      const seance = d.seanceId ? s.get('seances', d.seanceId) : null;
      const monAvis = s.find('avis', (a) => a.demandeId === d.id && a.relecteurId === ctx.user.id);
      return {
        demandeId: d.id, version: v ? v.numero : '', versionId: d.versionId, statut: d.statut, libelleStatut: R.STATUTS_DEMANDE[d.statut], seance: seance ? seance.date : null,
        versionDoc: v ? P.documentVue(app, v.documentId) : null, lienSource: v ? v.lienSource : null,
        avis: s.filter('avis', (a) => a.demandeId === d.id).map((a) => avisVue(app, a)),
        peutRelire: H.peutRelire(ctx, projet, d) && ['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE', 'EXAMINEE'].includes(d.statut),
        peutRendreSansRemarque: H.peutRelire(ctx, projet, d) && !s.find('remarques', (r) => r.demandeId === d.id && r.auteurId === ctx.user.id) && (!monAvis || monAvis.statut === 'ATTENDU'),
      };
    }),
    domaines: app.params.domainesRelecture,
    versions: s.filter('versions', (v) => v.datId === datId).map((v) => ({ id: v.id, numero: v.numero, statut: v.statut })),
  };
}

module.exports = {
  controlePresentation, obstaclesDat, preTascTenue, dernierePreTasc, debutCycle, avisVue, roleRelecteur,
  ajouterRemarque, modifierRemarque, repondre, accepter, rouvrir, ecarter, rendreAvis, registre, vueRemarque,
};
