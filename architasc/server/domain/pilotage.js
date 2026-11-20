'use strict';
/**
 * Chapitre 6 — Tableau de bord (chaque chiffre ouvre sa liste détaillée, avec le même
 * périmètre d'habilitation) ; Chapitre 1 — Recherche et espaces de travail.
 */
const { addDays, diffDays, normalize, fmtDate } = require('../core/util');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');
const F = require('./fiches');

/* ------------------------------------------------------------ Éléments de liste */

function itemProjet(app, p) {
  return { cle: p.id, titre: `${p.id} — ${p.intitule}`, details: [p.entite, `Architecte : ${app.nom(p.architecteReferentId)}`, p.phase], lien: `#/projets/${p.id}` };
}
function itemDat(app, d) {
  const p = app.store.get('projets', d.projetId);
  return { cle: d.id, titre: `${p.id} — ${P.libType(app, d.type)} « ${d.titre} »`, details: [R.ETAPES_DAT[d.etape], `${d.avancement} %`, app.nom(d.proprietaireId)], statut: d.etape, lien: `#/dats/${d.id}` };
}
function itemSeance(app, se, n) {
  return { cle: se.id, titre: `${R.COMITES[se.type]} du ${fmtDate(se.dateEffective || se.date)} à ${se.heure}`, details: [se.lieu, `${n} dossier(s)`, R.STATUTS_SEANCE[se.statut]], date: se.dateEffective || se.date, lien: `#/seances/${se.id}` };
}
function itemDemande(app, d) {
  const dat = app.store.get('dats', d.datId);
  const p = app.store.get('projets', d.projetId);
  const v = app.store.get('versions', d.versionId);
  const se = d.seanceId ? app.store.get('seances', d.seanceId) : null;
  return {
    cle: d.id, titre: `${p.intitule} — ${P.libType(app, dat.type)} ${v ? v.numero : ''}`,
    details: [R.COMITES[d.typeComite], R.STATUTS_DEMANDE[d.statut], `souhaitée ${fmtDate(d.dateSouhaitee)}`, se ? `séance ${fmtDate(se.date)}` : null, d.dateDemande && d.dateConfirmation ? `délai ${diffDays(d.dateDemande, d.dateConfirmation)} j` : null].filter(Boolean),
    date: d.dateEffective || (se && se.date) || d.dateSouhaitee, lien: `#/dats/${dat.id}?onglet=passages`,
  };
}
function itemDecision(app, dec) {
  const dat = app.store.get('dats', dec.datId);
  const p = app.store.get('projets', dec.projetId);
  const v = app.store.get('versions', dec.versionId);
  return { cle: dec.id, titre: `${p.intitule} — ${P.libType(app, dat.type)} ${v ? v.numero : ''}`, details: [R.ISSUES[dec.issue], `TASC du ${fmtDate(dec.date)}`], statut: dec.issue, date: dec.date, lien: `#/dats/${dat.id}?onglet=decisions` };
}
function itemRemarque(app, r, today) {
  const dat = app.store.get('dats', r.datId);
  return { cle: r.id, titre: `${r.id} — ${r.texte.slice(0, 110)}`, details: [`${r.projetId} · ${P.libType(app, dat.type)}`, r.domaine, R.STATUTS_REMARQUE[r.statut], `échéance ${fmtDate(r.echeance)}`, app.nom(r.responsableId)], enRetard: r.echeance && r.echeance < today, lien: `#/dats/${r.datId}?onglet=relecture` };
}
function itemReserve(app, r, today) {
  const dat = app.store.get('dats', r.datId);
  return { cle: r.id, titre: `${r.id} — ${r.libelle}`, details: [`${r.projetId} · ${P.libType(app, dat.type)}`, R.STATUTS_RESERVE[r.statut], `échéance ${fmtDate(r.echeance)}`, app.nom(r.responsableId)], enRetard: r.statut !== 'LEVEE' && r.echeance < today, lien: `#/dats/${r.datId}?onglet=decisions` };
}
function itemPublication(app, pub) {
  const dat = app.store.get('dats', pub.datId);
  const v = app.store.get('versions', pub.versionId);
  return { cle: pub.id, titre: `${pub.projetId} — ${P.libType(app, dat.type)} ${v.numero}`, details: [R.STATUTS_PUBLICATION[pub.statut], pub.erreur || ''].filter(Boolean), statut: pub.statut, lien: `#/dats/${dat.id}?onglet=publication` };
}
function itemFiche(app, ctx, f) {
  const p = app.store.get('projets', f.projetId);
  const detail = f.type !== 'DPO' || H.peutVoirDetailDpo(ctx, p, f);
  return { cle: f.id, titre: `${p.id} — Fiche ${R.TYPES_FICHE[f.type]}`, details: [R.STATUTS_FICHE[f.statut], app.nom(f.proprietaireId), f.echeance ? `échéance ${fmtDate(f.echeance)}` : null, f.motifNA || null, f.type === 'DPO' && detail && f.data.referenceDpo ? `réf. ${f.data.referenceDpo}` : null].filter(Boolean), lien: `#/fiches/${f.id}` };
}

/* ------------------------------------------------------------- Indicateurs */

function calculer(app, ctx, periode = {}) {
  const s = app.store;
  const today = ctx.today;
  const du = periode.du || addDays(today, -90);
  const au = periode.au || today;
  const dansPeriode = (d) => d && d >= du && d <= au;
  const vis = H.projetsVisibles(ctx);
  const visIds = new Set(vis.map((p) => p.id));
  const actifs = vis.filter((p) => p.statut === 'ACTIF');
  const actifIds = new Set(actifs.map((p) => p.id));
  const L = {};
  const V = {};

  // Portefeuille à date (les révisions d'un DAT comptent pour un seul livrable)
  const dats = s.filter('dats', (d) => actifIds.has(d.projetId));
  L['portefeuille.projets'] = { libelle: 'Projets actifs', items: actifs.map((p) => itemProjet(app, p)) };
  L['portefeuille.dats'] = { libelle: 'DAT distincts (projets actifs)', items: dats.map((d) => itemDat(app, d)) };
  const ventil = (cleBase, libBase, keyFn, labelFn) => {
    const groupes = {};
    for (const d of dats) { const k = keyFn(d); (groupes[k] = groupes[k] || []).push(d); }
    const out = [];
    for (const [k, l] of Object.entries(groupes)) {
      const cle = `${cleBase}.${k}`;
      L[cle] = { libelle: `${libBase} : ${labelFn(k)}`, items: l.map((d) => itemDat(app, d)) };
      out.push({ cle, code: k, libelle: labelFn(k), valeur: l.length });
    }
    return out.sort((a, b) => b.valeur - a.valeur || a.libelle.localeCompare(b.libelle));
  };
  V.portefeuille = {
    projets: actifs.length,
    dats: dats.length,
    parType: R.TYPES_DAT.map((t) => { const l = dats.filter((d) => d.type === t); L[`portefeuille.type.${t}`] = { libelle: `DAT de type ${P.libType(app, t)}`, items: l.map((d) => itemDat(app, d)) }; return { cle: `portefeuille.type.${t}`, code: t, libelle: P.libType(app, t), valeur: l.length }; }),
    parEtape: Object.keys(R.ETAPES_DAT).map((e) => { const l = dats.filter((d) => d.etape === e); L[`portefeuille.etape.${e}`] = { libelle: `DAT à l'étape « ${R.ETAPES_DAT[e]} »`, items: l.map((d) => itemDat(app, d)) }; return { cle: `portefeuille.etape.${e}`, code: e, libelle: R.ETAPES_DAT[e], valeur: l.length }; }),
    parArchitecte: ventil('portefeuille.architecte', 'DAT pilotés par', (d) => d.proprietaireId, (k) => app.nom(k)),
    parEntite: ventil('portefeuille.entite', 'DAT de l’entité', (d) => s.get('projets', d.projetId).entite, (k) => k),
  };

  // Activité des comités (date effective) : séances et passages comptés séparément
  const demandesVis = s.filter('demandes', (d) => visIds.has(d.projetId));
  const passages = demandesVis.filter((d) => ['EXAMINEE', 'AJOURNEE'].includes(d.statut) && dansPeriode(d.dateEffective));
  const seancesVisibles = (se) => H.has(ctx, ...H.VUE_GLOBALE) || demandesVis.some((d) => d.seanceId === se.id);
  const tenues = s.filter('seances', (se) => se.statut === 'TENUE' && dansPeriode(se.dateEffective || se.date) && seancesVisibles(se));
  V.comites = {};
  for (const t of ['PRE_TASC', 'TASC']) {
    const st = tenues.filter((se) => se.type === t);
    const pa = passages.filter((d) => d.typeComite === t);
    L[`comites.seances.${t}`] = { libelle: `Séances ${R.COMITES[t]} tenues`, items: st.map((se) => itemSeance(app, se, pa.filter((d) => d.seanceId === se.id).length)) };
    L[`comites.passages.${t}`] = { libelle: `Passages de dossiers en ${R.COMITES[t]}`, items: pa.map((d) => itemDemande(app, d)) };
    V.comites[t] = { seances: st.length, passages: pa.length };
  }

  // Décisions
  const decisionsVis = s.filter('decisions', (d) => visIds.has(d.projetId));
  V.decisions = { periode: {}, portefeuille: {} };
  for (const i of Object.keys(R.ISSUES)) {
    const l = decisionsVis.filter((d) => d.issue === i && dansPeriode(d.date));
    L[`decisions.periode.${i}`] = { libelle: `Décisions « ${R.ISSUES[i]} » sur la période`, items: l.map((d) => itemDecision(app, d)) };
    V.decisions.periode[i] = l.length;
    const dl = dats.filter((d) => d.derniereDecisionId && (s.get('decisions', d.derniereDecisionId) || {}).issue === i);
    L[`decisions.portefeuille.${i}`] = { libelle: `DAT dont la dernière décision est « ${R.ISSUES[i]} »`, items: dl.map((d) => itemDat(app, d)) };
    V.decisions.portefeuille[i] = dl.length;
  }
  const jamais = dats.filter((d) => !d.derniereDecisionId);
  L['decisions.portefeuille.JAMAIS'] = { libelle: 'DAT jamais examinés en TASC', items: jamais.map((d) => itemDat(app, d)) };
  V.decisions.portefeuille.JAMAIS = jamais.length;
  const ajourn = demandesVis.filter((d) => d.statut === 'AJOURNEE' && dansPeriode(d.dateEffective));
  L['decisions.periode.AJOURNE'] = { libelle: 'Dossiers ajournés (sans décision) sur la période', items: ajourn.map((d) => itemDemande(app, d)) };
  V.decisions.periode.AJOURNE = ajourn.length;

  // Planification
  const attente = demandesVis.filter((d) => R.DEMANDES_A_PLANIFIER.includes(d.statut));
  const aVenir = s.filter('seances', (se) => se.statut === 'PLANIFIEE' && se.date >= today && demandesVis.some((d) => d.seanceId === se.id && d.statut === 'CONFIRMEE'));
  const depassees = attente.filter((d) => d.dateSouhaitee < today);
  const confirmees = demandesVis.filter((d) => d.dateDemande && d.dateConfirmation && dansPeriode(d.dateConfirmation));
  const delais = confirmees.map((d) => diffDays(d.dateDemande, d.dateConfirmation));
  L['planification.attente'] = { libelle: 'Demandes en attente de confirmation', items: attente.map((d) => itemDemande(app, d)) };
  L['planification.aVenir'] = { libelle: 'Séances confirmées à venir', items: aVenir.map((se) => itemSeance(app, se, demandesVis.filter((d) => d.seanceId === se.id && d.statut === 'CONFIRMEE').length)) };
  L['planification.depassees'] = { libelle: 'Dates souhaitées dépassées sans confirmation', items: depassees.map((d) => itemDemande(app, d)) };
  L['planification.delai'] = { libelle: 'Confirmations de la période (délai = confirmation − demande)', items: confirmees.map((d) => itemDemande(app, d)) };
  V.planification = {
    attente: attente.length, aVenir: aVenir.length, depassees: depassees.length,
    delaiMoyen: delais.length ? Math.round((delais.reduce((a, b) => a + b, 0) / delais.length) * 10) / 10 : null, nbConfirmations: delais.length,
  };

  // Travail restant
  const rb = s.filter('remarques', (r) => visIds.has(r.projetId) && actifIds.has(r.projetId) && r.bloquant && R.REMARQUES_OUVERTES.includes(r.statut));
  const rnl = s.filter('reserves', (r) => visIds.has(r.projetId) && r.statut !== 'LEVEE');
  const rech = rnl.filter((r) => r.echeance < today);
  const pdf = s.filter('publications', (p) => visIds.has(p.projetId) && ['A_PUBLIER', 'EN_COURS', 'EN_ERREUR', 'EN_ATTENTE_LEVEE'].includes(p.statut));
  L['travail.remarquesBloquantes'] = { libelle: 'Remarques bloquantes ouvertes', items: rb.map((r) => itemRemarque(app, r, today)) };
  L['travail.reserves'] = { libelle: 'Réserves non levées', items: rnl.map((r) => itemReserve(app, r, today)) };
  L['travail.reservesEchues'] = { libelle: 'Réserves non levées dont l’échéance est dépassée', items: rech.map((r) => itemReserve(app, r, today)) };
  L['travail.pdf'] = { libelle: 'DAT validés dont le PDF attend sa publication', items: pdf.map((p) => itemPublication(app, p)) };
  V.travail = { remarquesBloquantes: rb.length, reserves: rnl.length, reservesEchues: rech.length, pdf: pdf.length, pdfErreur: pdf.filter((p) => p.statut === 'EN_ERREUR').length };

  // Fiches métier par domaine
  const fiches = s.filter('fiches', (f) => actifIds.has(f.projetId));
  V.fiches = Object.keys(R.TYPES_FICHE).map((t) => {
    const l = fiches.filter((f) => f.type === t);
    const syn = F.synthese(l);
    const cat = {
      faites: l.filter((f) => f.statut === 'TERMINEE'),
      pasFaites: l.filter((f) => ['A_FAIRE', 'EN_COURS', 'SOUMISE'].includes(f.statut)),
      aQualifier: l.filter((f) => f.statut === 'A_QUALIFIER'),
      nonApplicables: l.filter((f) => f.statut === 'NON_APPLICABLE'),
      applicables: l.filter((f) => f.statut !== 'NON_APPLICABLE'),
    };
    const libs = { faites: 'terminées', pasFaites: 'restant à faire', aQualifier: 'à qualifier', nonApplicables: 'non applicables', applicables: 'applicables' };
    for (const [k, items] of Object.entries(cat)) L[`fiches.${t}.${k}`] = { libelle: `Fiches ${R.TYPES_FICHE[t]} ${libs[k]}`, items: items.map((f) => itemFiche(app, ctx, f)) };
    return { type: t, libelle: R.TYPES_FICHE[t], ...syn };
  });

  return { periode: { du, au }, valeurs: V, listes: L };
}

function tableauDeBord(app, ctx, q) {
  const r = calculer(app, ctx, q);
  return { periode: r.periode, valeurs: r.valeurs, perimetre: H.has(ctx, ...H.VUE_GLOBALE) ? 'Département (vue globale)' : 'Vos projets uniquement' };
}

function listeIndicateur(app, ctx, q) {
  const r = calculer(app, ctx, q);
  const l = r.listes[q.cle];
  return l ? { cle: q.cle, libelle: l.libelle, items: l.items, periode: r.periode } : { cle: q.cle, libelle: 'Indicateur inconnu', items: [], periode: r.periode };
}

/* ------------------------------------------------------------------ Recherche */

const ROLES_RECHERCHE = { CHEF_PROJET: 'Chef de projet', RESP_SOLUTION: 'Responsable solution', REFERENT_SSI: 'Référent SSI', ARCHITECTE_SI: 'Architecte' };

function rechercher(app, ctx, q = {}) {
  const s = app.store;
  const t = normalize(q.q);
  const resultats = [];
  const projets = H.projetsVisibles(ctx).filter((p) => q.archives === 'true' || q.archives === true || p.statut === 'ACTIF' || t);
  for (const p of projets) {
    const raisons = [];
    if (t) {
      if (normalize(p.id).includes(t) || normalize(p.intitule).includes(t)) raisons.push('Code ou nom du projet');
      const personnes = [];
      for (const e of p.equipe || []) if (ROLES_RECHERCHE[e.role] && e.personneId) personnes.push([ROLES_RECHERCHE[e.role], e.personneId]);
      personnes.push(['Architecte référent', p.architecteReferentId]);
      for (const d of s.filter('dats', (x) => x.projetId === p.id)) personnes.push([`Architecte du ${P.libType(app, d.type)}`, d.proprietaireId]);
      for (const [role, pid] of personnes) if (normalize(app.nom(pid)).includes(t)) raisons.push(`${role} : ${app.nom(pid)}`);
      if (H.peutVoirDetailDpo(ctx, p)) {
        for (const f of s.filter('fiches', (x) => x.projetId === p.id && x.type === 'DPO')) if (f.data && f.data.referenceDpo && normalize(f.data.referenceDpo).includes(t)) raisons.push(`Référence DPO : ${f.data.referenceDpo}`);
      }
      if (!raisons.length) continue;
    }
    let dats = s.filter('dats', (d) => d.projetId === p.id);
    const filtreDat = q.typeDat || q.decision || q.du || q.au;
    if (q.typeDat) dats = dats.filter((d) => d.type === q.typeDat);
    if (q.decision) dats = dats.filter((d) => (q.decision === 'AUCUNE' ? !d.derniereDecisionId : d.derniereDecisionId && (s.get('decisions', d.derniereDecisionId) || {}).issue === q.decision));
    if (q.du || q.au) {
      dats = dats.filter((d) => s.filter('demandes', (x) => x.datId === d.id && !['BROUILLON', 'ANNULEE'].includes(x.statut)).some((x) => {
        const se = x.seanceId ? s.get('seances', x.seanceId) : null;
        const date = x.dateEffective || (se && se.date) || x.dateSouhaitee;
        return (!q.du || date >= q.du) && (!q.au || date <= q.au);
      }));
    }
    if (filtreDat && !dats.length) continue;
    if (q.etatFiche) {
      const [type, statut] = q.etatFiche.includes(':') ? q.etatFiche.split(':') : [null, q.etatFiche];
      const ok = s.filter('fiches', (f) => f.projetId === p.id && (!type || f.type === type)).some((f) => f.statut === statut || (statut === 'PAS_FAITE' && ['A_FAIRE', 'EN_COURS', 'SOUMISE'].includes(f.statut)));
      if (!ok) continue;
    }
    resultats.push({
      projet: { id: p.id, intitule: p.intitule, entite: p.entite, statut: p.statut, architecte: app.nom(p.architecteReferentId), lien: `#/projets/${p.id}` },
      raisons: raisons.length ? raisons : ['Filtres'],
      dats: dats.map((d) => {
        const dec = d.derniereDecisionId ? s.get('decisions', d.derniereDecisionId) : null;
        return { id: d.id, libelle: `${P.libType(app, d.type)} — ${d.titre}`, etape: R.ETAPES_DAT[d.etape], decision: dec ? R.ISSUES[dec.issue] : null, lien: `#/dats/${d.id}` };
      }),
    });
  }
  return { total: resultats.length, resultats };
}

/* ---------------------------------------------------------- Espaces de travail */

function prochaineActionDat(app, ctx, dat) {
  const s = app.store;
  const parc = app.params.parcours[dat.type];
  const active = s.find('demandes', (d) => d.datId === dat.id && R.DEMANDES_ACTIVES.includes(d.statut));
  const me = ctx.user.id;
  const secretariat = 'Secrétariat TASC';
  if (active) {
    const c = R.COMITES[active.typeComite];
    if (['BROUILLON', 'A_ENVOYER'].includes(active.statut)) {
      const el = require('./demandes').eligibilite(app, dat, active.typeComite, active.versionId);
      return { action: active.statut === 'A_ENVOYER' ? `Relancer l'envoi de la demande de ${c}` : el.ok ? `Vérifier et envoyer la demande de ${c}` : `Atteindre ${el.seuil} % (actuel ${dat.avancement} %) pour envoyer la demande de ${c}`, echeance: active.dateSouhaitee, attendu: app.nom(me), lien: `#/dats/${dat.id}?onglet=passages` };
    }
    if (active.statut === 'CONTRE_PROPOSITION') return { action: `Accepter la date proposée (${fmtDate(active.dateProposee)})`, echeance: active.dateProposee, attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}?onglet=passages` };
    if (active.statut === 'ENVOYEE') return { action: `Confirmation du créneau de ${c}`, echeance: active.dateSouhaitee, attendu: secretariat, lien: `#/dats/${dat.id}?onglet=passages` };
    const se = s.get('seances', active.seanceId);
    if (active.ecartSource) return { action: 'Substituer ou maintenir la version (source modifiée)', echeance: se.date, attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}?onglet=passages` };
    if (active.typeComite === 'PRE_TASC') {
      const att = s.filter('avis', (a) => a.demandeId === active.id && a.statut === 'ATTENDU');
      return { action: att.length ? `${att.length} avis de relecture attendu(s) avant la Pré-TASC` : 'Présenter le dossier en Pré-TASC', echeance: se.date, attendu: att.length ? att.map((a) => app.nom(a.relecteurId)).join(', ') : app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}?onglet=relecture` };
    }
    return { action: `Présenter le dossier en TASC (${fmtDate(se.date)})`, echeance: se.date, attendu: app.nom(dat.proprietaireId), lien: `#/seances/${se.id}` };
  }
  const rems = s.filter('remarques', (r) => r.datId === dat.id && ['OUVERTE', 'ROUVERTE'].includes(r.statut));
  const aVerifier = s.filter('remarques', (r) => r.datId === dat.id && r.statut === 'REPONDUE');
  switch (dat.etape) {
    case 'REDACTION':
      return dat.avancement < parc.seuilPreTasc
        ? { action: `Rédiger : atteindre ${parc.seuilPreTasc} % (actuel ${dat.avancement} %) puis demander la Pré-TASC`, echeance: null, attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}` }
        : { action: 'Demander une Pré-TASC', echeance: null, attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}` };
    case 'TRAITEMENT':
    case 'AJOURNE':
    case 'NON_VALIDE': {
      if (rems.length) return { action: `Répondre à ${rems.length} remarque(s) (${rems.filter((r) => r.bloquant).length} bloquante(s))`, echeance: rems.map((r) => r.echeance).filter(Boolean).sort()[0], attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}?onglet=relecture` };
      if (aVerifier.length) return { action: `${aVerifier.length} réponse(s) à vérifier par les relecteurs`, echeance: aVerifier.map((r) => r.echeance).filter(Boolean).sort()[0], attendu: [...new Set(aVerifier.map((r) => app.nom(r.auteurId)))].join(', '), lien: `#/dats/${dat.id}?onglet=relecture` };
      const c = require('./relecture').controlePresentation(app, dat, dat.versionCouranteId);
      const bl = c.motifs.filter((m) => m.niveau === 'BLOQUANT');
      if (dat.etape === 'NON_VALIDE') return { action: 'Préparer une version corrigée et demander un nouveau passage en TASC', echeance: null, attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}` };
      return { action: bl.length ? `Lever les obstacles avant TASC : ${bl[0].message}` : 'Demander une TASC', echeance: null, attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}?onglet=controle` };
    }
    case 'VALIDE':
    case 'VALIDE_RESERVE': {
      const pub = s.find('publications', (p) => p.datId === dat.id && ['A_PUBLIER', 'EN_ERREUR'].includes(p.statut));
      if (pub) return { action: pub.statut === 'EN_ERREUR' ? 'Reprendre la publication du PDF (en erreur)' : 'Publier le PDF de référence', echeance: null, attendu: app.nom(dat.proprietaireId), lien: `#/dats/${dat.id}?onglet=publication` };
      const res = s.filter('reserves', (r) => r.datId === dat.id && r.statut !== 'LEVEE');
      if (res.length) return { action: `Lever ${res.length} réserve(s)`, echeance: res.map((r) => r.echeance).sort()[0], attendu: [...new Set(res.map((r) => app.nom(r.statut === 'PREUVE_SOUMISE' ? r.autoriteId : r.responsableId)))].join(', '), lien: `#/dats/${dat.id}?onglet=decisions` };
      return null;
    }
    default:
      return null;
  }
}

function espace(app, ctx) {
  const s = app.store;
  const me = ctx.user.id;
  const today = ctx.today;
  const vis = H.projetsVisibles(ctx);
  const visIds = new Set(vis.map((p) => p.id));
  const actifIds = new Set(vis.filter((p) => p.statut === 'ACTIF').map((p) => p.id));
  const sections = [];
  const add = (cle, titre, description, items) => { if (items.length) sections.push({ cle, titre, description, items: items.map((i) => ({ ...i, enRetard: !!(i.echeance && i.echeance < today) })).sort((a, b) => (a.echeance || '9999').localeCompare(b.echeance || '9999')) }); };
  const proj = (id) => { const p = s.get('projets', id); return { id: p.id, intitule: p.intitule }; };

  // Architecte : mes dossiers
  const mesDats = s.filter('dats', (d) => actifIds.has(d.projetId) && d.proprietaireId === me);
  add('dossiers', 'Mes dossiers', 'DAT que vous pilotez et leur prochaine action.', mesDats.map((d) => {
    const pa = prochaineActionDat(app, ctx, d);
    return pa && { projet: proj(d.projetId), objet: `${P.libType(app, d.type)} — ${d.titre} (${R.ETAPES_DAT[d.etape]}, ${d.avancement} %)`, prochaineAction: pa.action, echeance: pa.echeance, attendu: pa.attendu, lien: pa.lien };
  }).filter(Boolean));

  add('corrections', 'Corrections attendues', 'Remarques de relecture auxquelles vous devez répondre.', s.filter('remarques', (r) => r.responsableId === me && ['OUVERTE', 'ROUVERTE'].includes(r.statut) && visIds.has(r.projetId)).map((r) => {
    const d = s.get('dats', r.datId);
    return { projet: proj(r.projetId), objet: `${r.id}${r.bloquant ? ' (bloquante)' : ''} · ${P.libType(app, d.type)} · ${r.domaine} : ${r.texte.slice(0, 90)}`, prochaineAction: r.statut === 'ROUVERTE' ? 'Répondre à nouveau (point rouvert)' : 'Répondre : corrigée ou non reprise', echeance: r.echeance, attendu: app.nom(me), lien: `#/dats/${r.datId}?onglet=relecture` };
  }));

  // Relecteur
  const avisAttendus = s.filter('avis', (a) => a.relecteurId === me && a.statut === 'ATTENDU').filter((a) => { const d = s.get('demandes', a.demandeId); return d && ['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(d.statut); });
  add('avis', 'Avis à rendre', 'Pré-TASC pour lesquelles votre avis est attendu (remarques ou « Sans remarque »).', avisAttendus.map((a) => {
    const d = s.get('demandes', a.demandeId);
    const dat = s.get('dats', d.datId);
    const v = s.get('versions', d.versionId);
    const se = d.seanceId ? s.get('seances', d.seanceId) : null;
    return { projet: proj(d.projetId), objet: `${P.libType(app, dat.type)} ${v.numero} — ${dat.titre}`, prochaineAction: 'Relire la version soumise et rendre votre avis', echeance: se ? se.date : d.dateSouhaitee, attendu: app.nom(me), lien: `#/dats/${dat.id}?onglet=relecture` };
  }));
  add('verifications', 'Réponses à vérifier', 'Réponses de l’architecte à vos remarques : acceptez ou rouvrez le point.', s.filter('remarques', (r) => r.auteurId === me && r.statut === 'REPONDUE' && visIds.has(r.projetId)).map((r) => ({
    projet: proj(r.projetId), objet: `${r.id} · ${r.texte.slice(0, 90)}`, prochaineAction: 'Accepter la réponse ou rouvrir le point', echeance: r.echeance, attendu: app.nom(me), lien: `#/dats/${r.datId}?onglet=relecture`,
  })));

  // Secrétariat
  if (H.peutPlanifier(ctx)) {
    add('planifier', 'Demandes à planifier', 'Demandes envoyées en attente de créneau (une demande envoyée ne vaut pas confirmation).', s.filter('demandes', (d) => R.DEMANDES_A_PLANIFIER.includes(d.statut)).map((d) => {
      const dat = s.get('dats', d.datId);
      const v = s.get('versions', d.versionId);
      return { projet: proj(d.projetId), objet: `${R.COMITES[d.typeComite]} — ${P.libType(app, dat.type)} ${v.numero} (${d.dureeMin} min)`, prochaineAction: d.statut === 'CONTRE_PROPOSITION' ? `Attente de l'architecte (date proposée ${fmtDate(d.dateProposee)})` : 'Fixer le créneau ou proposer une autre date', echeance: d.dateSouhaitee, attendu: d.statut === 'CONTRE_PROPOSITION' ? app.nom(dat.proprietaireId) : 'Secrétariat TASC', lien: '#/seances?onglet=demandes' };
    }));
    add('seances', 'Séances à tenir et comptes rendus', 'Séances planifiées des 15 prochains jours et comptes rendus à préparer ou publier.', [
      ...s.filter('seances', (se) => se.statut === 'PLANIFIEE' && se.date <= addDays(today, 15)).map((se) => ({ projet: null, objet: `${R.COMITES[se.type]} du ${fmtDate(se.date)} à ${se.heure} — ${se.lieu}`, prochaineAction: se.date < today ? 'Clôturer la séance (points à traiter)' : 'Préparer et tenir la séance', echeance: se.date, attendu: 'Secrétariat TASC', lien: `#/seances/${se.id}` })),
      ...s.filter('seances', (se) => se.statut === 'TENUE' && ['BROUILLON', 'VISE', 'EN_ERREUR'].includes(se.cr.statut)).map((se) => ({ projet: null, objet: `Compte rendu ${R.COMITES[se.type]} du ${fmtDate(se.date)}`, prochaineAction: se.cr.statut === 'BROUILLON' ? 'Préparer le CR et le soumettre au visa' : se.cr.statut === 'EN_ERREUR' ? 'Reprendre la publication du CR' : 'Publier le CR visé', echeance: se.date, attendu: 'Secrétariat TASC', lien: `#/seances/${se.id}?onglet=cr` })),
    ]);
  }

  // Présidence
  if (H.has(ctx, 'PRESIDENCE') || s.find('seances', (se) => se.delegataireId === me && se.statut !== 'ANNULEE')) {
    add('presidence', 'Décisions et visas', 'Séances TASC à présider et comptes rendus à viser.', [
      ...s.filter('seances', (se) => se.type === 'TASC' && se.statut === 'PLANIFIEE' && H.peutDecider(ctx, se) && s.find('demandes', (d) => d.seanceId === se.id && d.statut === 'CONFIRMEE')).map((se) => ({ projet: null, objet: `TASC du ${fmtDate(se.date)} — ${s.filter('demandes', (d) => d.seanceId === se.id && d.statut === 'CONFIRMEE').length} dossier(s)`, prochaineAction: 'Entériner les décisions en séance', echeance: se.date, attendu: app.nom(me), lien: `#/seances/${se.id}` })),
      ...s.filter('seances', (se) => se.cr.statut === 'A_VISER' && H.peutDecider(ctx, se)).map((se) => ({ projet: null, objet: `Compte rendu ${R.COMITES[se.type]} du ${fmtDate(se.date)}`, prochaineAction: 'Viser le compte rendu', echeance: se.date, attendu: app.nom(me), lien: `#/seances/${se.id}?onglet=cr` })),
    ]);
  }

  // Réserves
  add('reserves', 'Réserves', 'Réserves dont vous êtes responsable ou autorité de levée.', s.filter('reserves', (r) => visIds.has(r.projetId) && ((r.responsableId === me && r.statut === 'OUVERTE') || (r.autoriteId === me && r.statut === 'PREUVE_SOUMISE'))).map((r) => ({
    projet: proj(r.projetId), objet: r.libelle, prochaineAction: r.statut === 'OUVERTE' ? 'Soumettre la preuve de levée' : 'Accepter ou refuser la levée', echeance: r.echeance, attendu: app.nom(r.statut === 'OUVERTE' ? r.responsableId : r.autoriteId), lien: `#/dats/${r.datId}?onglet=decisions`,
  })));

  // Actions attribuées
  add('actions', 'Actions attribuées', 'Actions issues des séances ou des décisions.', s.filter('actions', (a) => a.responsableId === me && a.statut === 'OUVERTE' && visIds.has(a.projetId)).map((a) => ({
    projet: proj(a.projetId), objet: a.libelle, prochaineAction: 'Renseigner l’avancement ou clore l’action', echeance: a.echeance, attendu: app.nom(me), lien: '#/reserves?onglet=actions',
  })));

  // Fiches métier
  const mesFiches = s.filter('fiches', (f) => actifIds.has(f.projetId) && !['TERMINEE', 'NON_APPLICABLE'].includes(f.statut) && (f.proprietaireId === me || (f.statut === 'SOUMISE' && H.estReferentMetier(ctx, s.get('projets', f.projetId), f) && !H.has(ctx, 'RESP_DEPT'))));
  add('fiches', 'Fiches métier', 'Fiches dont vous êtes propriétaire ou que vous devez instruire.', mesFiches.map((f) => ({
    projet: proj(f.projetId), objet: `Fiche ${R.TYPES_FICHE[f.type]} — ${R.STATUTS_FICHE[f.statut]}`, prochaineAction: f.statut === 'SOUMISE' ? 'Instruire : terminer ou demander un complément' : f.statut === 'A_QUALIFIER' ? 'Qualifier (applicable ou non)' : 'Compléter puis soumettre', echeance: f.echeance, attendu: app.nom(f.statut === 'SOUMISE' ? me : f.proprietaireId), lien: `#/fiches/${f.id}`,
  })));

  // Publications
  const pubs = s.filter('publications', (p) => visIds.has(p.projetId) && ['A_PUBLIER', 'EN_ERREUR'].includes(p.statut) && (H.peutPlanifier(ctx) || (s.get('dats', p.datId) || {}).proprietaireId === me));
  if (H.peutPlanifier(ctx)) add('publications', 'Publications', 'DAT validés dont le PDF attend sa publication.', pubs.map((p) => {
    const d = s.get('dats', p.datId);
    const v = s.get('versions', p.versionId);
    return { projet: proj(p.projetId), objet: `${P.libType(app, d.type)} ${v.numero} — ${R.STATUTS_PUBLICATION[p.statut]}`, prochaineAction: p.statut === 'EN_ERREUR' ? `Reprendre : ${p.erreur}` : 'Publier le PDF de référence', echeance: null, attendu: app.nom(d.proprietaireId), lien: `#/dats/${d.id}?onglet=publication` };
  }));

  // Responsable de département : affectations à compléter
  if (H.has(ctx, 'RESP_DEPT')) {
    add('affectations', 'Affectations à compléter', 'Projets actifs dont des rôles d’équipe sont à affecter.', vis.filter((p) => p.statut === 'ACTIF').map((p) => {
      const vac = (p.equipe || []).filter((e) => !e.personneId && !['PRA', 'POSTE_TRAVAIL'].includes(e.role)).map((e) => (R.ROLES_EQUIPE.find((r) => r.code === e.role) || {}).libelle);
      return vac.length ? { projet: { id: p.id, intitule: p.intitule }, objet: `Rôles à affecter : ${vac.join(', ')}`, prochaineAction: 'Compléter l’équipe', echeance: null, attendu: app.nom(me), lien: `#/projets/${p.id}?onglet=equipe` } : null;
    }).filter(Boolean));
  }

  return { sections, total: sections.reduce((n, x) => n + x.items.length, 0) };
}

module.exports = { calculer, tableauDeBord, listeIndicateur, rechercher, espace, prochaineActionDat };
