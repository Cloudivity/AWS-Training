'use strict';
/**
 * Chapitre 4 — Remplacement des fiches Excel : SAM, SBD, DPO, SLR/SLA.
 */
const { err, assert, isBlank, clone, fmtDate } = require('../core/util');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });

function donneesInitiales(app, type) {
  switch (type) {
    case 'SAM': return { produits: [], referentSamId: null, avis: '', avisCommentaire: '', dateAvis: '' };
    case 'SBD': {
      const q = app.params.questionnaireSbd;
      return { perimetreExamine: '', questionnaireVersion: q.version, questions: q.questions.map((x) => ({ id: x.id, theme: x.theme, libelle: x.libelle, reponse: '', ecart: '', action: '' })), avisReferent: '', avisCommentaire: '', dateAvis: '' };
    }
    case 'DPO': return { applicabilite: 'A_DETERMINER', objetSaisine: '', dateTransmission: '', interlocuteurId: null, referenceDpo: '', etat: '', dateRetour: '', commentaire: '' };
    case 'SLR_SLA': return { lignes: [], accordResponsable: false, responsableAccordId: null, dateAccord: '' };
    default: return {};
  }
}

function masquerDpo(data) {
  const d = data || {};
  return { applicabilite: d.applicabilite, etat: d.etat, dateRetour: d.dateRetour, enAttenteReference: d.applicabilite !== 'NON' && !d.referenceDpo, masque: true };
}

/** Écart SLR/SLA : engagement retenu comparé à l'exigence demandée. */
function ecartSla(l) {
  const c = Number(String(l.cible ?? '').replace(',', '.'));
  const e = Number(String(l.engagement ?? '').replace(',', '.'));
  if (l.cible === '' || l.engagement === '' || l.cible == null || l.engagement == null || Number.isNaN(c) || Number.isNaN(e)) return { valeur: null, aArbitrer: false, libelle: '—' };
  const diff = +(e - c).toFixed(4);
  const defavorable = l.sens === 'BAS' ? diff > 0 : diff < 0;
  return { valeur: diff, aArbitrer: defavorable, libelle: diff === 0 ? 'Conforme' : `${diff > 0 ? '+' : ''}${String(diff).replace('.', ',')} ${l.unite || ''}`.trim() + (defavorable ? ' — écart à arbitrer' : ' — favorable') };
}

function champsManquants(app, f) {
  const req = (app.params.champsObligatoires || {})[f.type] || [];
  const d = f.data || {};
  const manquants = [];
  for (const c of req) {
    if (c === 'referenceDpo' && (!app.params.referenceDpoExigee || d.applicabilite === 'NON')) continue;
    if (c === 'accordResponsable' ? !d.accordResponsable : isBlank(d[c])) manquants.push(R.LIBELLES_CHAMPS[c] || c);
  }
  if (f.type === 'SAM' && !(d.produits || []).length) manquants.push('Au moins un produit');
  if (f.type === 'SLR_SLA' && !(d.lignes || []).length) manquants.push('Au moins une exigence de service');
  if (f.type === 'SBD' && (d.questions || []).some((q) => isBlank(q.reponse))) manquants.push('Réponses au questionnaire SBD');
  if (isBlank(f.proprietaireId)) manquants.push('Propriétaire');
  return manquants;
}

function exigerFiche(app, ctx, id) {
  const f = app.store.get('fiches', id);
  assert(f, err.notFound('Fiche introuvable.'));
  const projet = P.exigerProjet(app, ctx, f.projetId);
  return { f, projet };
}

function vueFicheResume(app, ctx, projet, f) {
  const detail = f.type !== 'DPO' || H.peutVoirDetailDpo(ctx, projet, f);
  const d = f.data || {};
  return {
    id: f.id, type: f.type, libelleType: R.TYPES_FICHE[f.type], statut: f.statut, libelleStatut: R.STATUTS_FICHE[f.statut], faite: f.statut === 'TERMINEE',
    motifNA: f.motifNA || '', proprietaire: app.nom(f.proprietaireId), proprietaireId: f.proprietaireId, echeance: f.echeance, perimetre: f.perimetre,
    enRetard: !!(f.echeance && f.echeance < ctx.today && !['TERMINEE', 'NON_APPLICABLE'].includes(f.statut)),
    datsCouverts: (f.datsCouverts || []).map((id) => { const x = app.store.get('dats', id); return x ? { id, libelle: P.libType(app, x.type) } : null; }).filter(Boolean),
    referenceDpo: f.type === 'DPO' ? (detail ? d.referenceDpo || null : null) : undefined,
    enAttenteReference: f.type === 'DPO' && f.statut !== 'NON_APPLICABLE' && d.applicabilite !== 'NON' && !d.referenceDpo,
    accesDetail: detail, dateMaj: f._maj,
    resume: resumeDonnees(f, detail),
  };
}

function resumeDonnees(f, detail) {
  const d = f.data || {};
  switch (f.type) {
    case 'SAM': return `${(d.produits || []).length} produit(s)${d.avis ? ' — avis : ' + d.avis : ''}`;
    case 'SBD': return `${(d.questions || []).filter((q) => q.reponse).length}/${(d.questions || []).length} réponses, ${(d.questions || []).filter((q) => q.ecart).length} écart(s)${d.avisReferent ? ' — avis : ' + d.avisReferent : ''}`;
    case 'DPO': return detail ? `${d.referenceDpo ? 'Réf. ' + d.referenceDpo : 'En attente de référence'}${d.etat ? ' — ' + d.etat : ''}` : `${d.etat || 'Suivi'} — détail réservé à l'espace habilité`;
    case 'SLR_SLA': return `${(d.lignes || []).length} exigence(s), ${(d.lignes || []).filter((l) => ecartSla(l).aArbitrer).length} écart(s) à arbitrer${d.accordResponsable ? ' — accord donné' : ''}`;
    default: return '';
  }
}

function vueFiche(app, ctx, id) {
  const { f, projet } = exigerFiche(app, ctx, id);
  const detail = f.type !== 'DPO' || H.peutVoirDetailDpo(ctx, projet, f);
  const data = detail ? clone(f.data) : masquerDpo(f.data);
  if (f.type === 'SLR_SLA' && data.lignes) data.lignes = data.lignes.map((l) => ({ ...l, ecart: ecartSla(l) }));
  if (f.type === 'DPO' && detail) data.interlocuteur = app.nom(data.interlocuteurId);
  const editable = H.peutEditerFiche(ctx, projet, f);
  const referent = H.estReferentMetier(ctx, projet, f);
  return {
    fiche: { ...vueFicheResume(app, ctx, projet, f), data, _rev: f._rev, historique: (f.historique || []).map((h) => ({ ...h, parNom: app.nom(h.par) })), complements: (f.complements || []).map((c) => ({ ...c, parNom: app.nom(c.par) })), datsCouvertsIds: f.datsCouverts || [] },
    projet: { id: projet.id, intitule: projet.intitule },
    dats: app.store.filter('dats', (d) => d.projetId === projet.id).map((d) => ({ id: d.id, libelle: `${P.libType(app, d.type)} — ${d.titre}` })),
    champsManquants: detail ? champsManquants(app, f) : [],
    questionnaireCourant: f.type === 'SBD' ? app.params.questionnaireSbd : null,
    droits: {
      editer: editable && !['TERMINEE', 'NON_APPLICABLE'].includes(f.statut),
      statuer: editable || referent,
      terminer: referent && ['SOUMISE', 'EN_COURS'].includes(f.statut),
      soumettre: editable && ['A_FAIRE', 'EN_COURS'].includes(f.statut),
      complement: referent && ['SOUMISE', 'TERMINEE'].includes(f.statut),
      nonApplicable: (editable || referent) && f.statut !== 'NON_APPLICABLE',
      requalifier: (editable || referent) && f.statut === 'NON_APPLICABLE',
      qualifier: (editable || referent) && f.statut === 'A_QUALIFIER',
      voirDetail: detail,
    },
  };
}

function creerFiche(app, ctx, projetId, b) {
  const projet = P.exigerProjet(app, ctx, projetId);
  const piloteDat = app.store.find('dats', (d) => d.projetId === projetId && d.proprietaireId === ctx.user.id);
  assert(H.peutPiloterProjet(ctx, projet) || piloteDat, err.forbidden('Seuls le responsable et les architectes du projet créent une fiche.'));
  assert(R.TYPES_FICHE[b.type], err.badRequest('Type de fiche invalide.'));
  const roleEq = H.ROLE_EQUIPE_FICHE[b.type];
  const membre = (projet.equipe || []).find((e) => e.role === roleEq && e.personneId);
  const f = app.store.insert('fiches', {
    projetId, type: b.type, statut: 'A_QUALIFIER', motifNA: '', proprietaireId: b.proprietaireId || (membre && membre.personneId) || null,
    echeance: b.echeance || null, perimetre: b.perimetre || '', datsCouverts: b.datsCouverts || [], data: donneesInitiales(app, b.type),
    historique: [{ date: ctx.now.toISOString(), par: ctx.user.id, action: 'CREATION', detail: '' }], complements: [],
  }, meta(ctx));
  app.log(ctx, { projetId, entite: 'fiche', entiteId: f.id, action: 'CREATION', libelle: `Fiche ${R.TYPES_FICHE[b.type]} créée (à qualifier)` });
  if (f.proprietaireId) app.notifier(ctx, [f.proprietaireId], `Fiche ${R.TYPES_FICHE[b.type]} à qualifier (${projetId})`, `#/fiches/${f.id}`);
  return f;
}

function nettoyerDonnees(type, data) {
  const d = clone(data || {});
  if (type === 'SAM') d.produits = (d.produits || []).map((p) => ({ solution: p.solution || '', editeur: p.editeur || '', modeLicence: p.modeLicence || '', perimetre: p.perimetre || '', justificatif: p.justificatif || '', pieceJointe: p.pieceJointe || '' }));
  if (type === 'SLR_SLA') d.lignes = (d.lignes || []).map((l) => ({ service: l.service || '', exigence: l.exigence || '', plage: l.plage || '', indicateur: l.indicateur || '', unite: l.unite || '', cible: l.cible ?? '', engagement: l.engagement ?? '', sens: l.sens === 'BAS' ? 'BAS' : 'HAUT', accord: !!l.accord, commentaire: l.commentaire || '' }));
  if (type === 'SBD') d.questions = (d.questions || []).map((q) => ({ id: q.id, theme: q.theme, libelle: q.libelle, reponse: q.reponse || '', ecart: q.ecart || '', action: q.action || '' }));
  return d;
}

function modifierFiche(app, ctx, id, b) {
  const { f, projet } = exigerFiche(app, ctx, id);
  assert(H.peutEditerFiche(ctx, projet, f), err.forbidden(f.type === 'DPO' ? 'Le détail DPO est réservé à l’espace habilité.' : 'Vous ne pouvez pas modifier cette fiche.'));
  assert(!['TERMINEE', 'NON_APPLICABLE'].includes(f.statut), err.rule('Fiche close : demandez un complément ou requalifiez-la pour la modifier.'));
  const patch = {};
  if (b.data) patch.data = { ...f.data, ...nettoyerDonnees(f.type, b.data) };
  for (const c of ['proprietaireId', 'echeance', 'perimetre', 'datsCouverts']) if (b[c] !== undefined) patch[c] = b[c];
  if (f.statut === 'A_FAIRE' && patch.data) patch.statut = 'EN_COURS';
  if (f.type === 'DPO' && patch.data && patch.data.referenceDpo !== (f.data || {}).referenceDpo && !H.has(ctx, 'DPO')) {
    throw err.forbidden(`La référence DPO provient du circuit DPO (${app.params.sourceReferenceDpo}) : seul le DPO la saisit.`);
  }
  patch.historique = [...(f.historique || []), { date: ctx.now.toISOString(), par: ctx.user.id, action: 'MODIFICATION', detail: patch.statut ? 'Passage en cours' : '' }];
  const { avant, apres } = app.store.update('fiches', id, patch, { ...meta(ctx), rev: b._rev });
  const champs = Object.keys(patch.data || {}).filter((k) => JSON.stringify((avant.data || {})[k]) !== JSON.stringify(apres.data[k]));
  app.log(ctx, {
    projetId: projet.id, entite: f.type === 'DPO' ? 'fiche-dpo' : 'fiche', entiteId: id, action: 'MODIFICATION',
    libelle: `Fiche ${R.TYPES_FICHE[f.type]} mise à jour${champs.length ? ' (' + champs.join(', ') + ')' : ''}`,
    avant: Object.fromEntries(champs.map((k) => [k, (avant.data || {})[k]])), apres: Object.fromEntries(champs.map((k) => [k, apres.data[k]])),
    sensible: f.type === 'DPO' && champs.includes('referenceDpo'),
  });
  return vueFiche(app, ctx, id);
}

function changerStatut(app, ctx, id, b) {
  const { f, projet } = exigerFiche(app, ctx, id);
  const editable = H.peutEditerFiche(ctx, projet, f);
  const referent = H.estReferentMetier(ctx, projet, f);
  assert(R.STATUTS_FICHE[b.statut], err.badRequest('Statut invalide.'));
  const cible = b.statut;
  if (cible === 'NON_APPLICABLE') {
    assert(editable || referent, err.forbidden());
    assert(!isBlank(b.motif), err.badRequest('« Non applicable » exige un motif.'));
  } else if (cible === 'TERMINEE') {
    assert(referent, err.forbidden(`Seul le référent ${R.TYPES_FICHE[f.type]} termine la fiche.`));
    const manquants = champsManquants(app, f);
    assert(!manquants.length, err.rule(`Champs obligatoires manquants pour terminer : ${manquants.join(', ')}.`, { manquants }));
  } else if (cible === 'SOUMISE') {
    assert(editable, err.forbidden());
    assert(['A_FAIRE', 'EN_COURS'].includes(f.statut), err.rule('Seule une fiche à faire ou en cours peut être soumise.'));
  } else if (cible === 'A_QUALIFIER') {
    assert(editable || referent, err.forbidden());
  } else {
    assert(editable || referent, err.forbidden());
  }
  const patch = { statut: cible, motifNA: cible === 'NON_APPLICABLE' ? b.motif : '' };
  patch.historique = [...(f.historique || []), { date: ctx.now.toISOString(), par: ctx.user.id, action: 'STATUT', detail: `${R.STATUTS_FICHE[f.statut]} → ${R.STATUTS_FICHE[cible]}${b.motif ? ' : ' + b.motif : ''}` }];
  app.store.update('fiches', id, patch, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, entite: 'fiche', entiteId: id, action: 'STATUT', libelle: `Fiche ${R.TYPES_FICHE[f.type]} : ${R.STATUTS_FICHE[f.statut]} → ${R.STATUTS_FICHE[cible]}`, avant: { statut: f.statut }, apres: { statut: cible, motif: b.motif || '' } });
  if (cible === 'SOUMISE') {
    const roleEq = H.ROLE_EQUIPE_FICHE[f.type];
    const refs = (projet.equipe || []).filter((e) => e.role === roleEq).map((e) => e.personneId);
    app.notifier(ctx, refs, `Fiche ${R.TYPES_FICHE[f.type]} soumise (${projet.id}) : à instruire`, `#/fiches/${id}`);
  }
  return vueFiche(app, ctx, id);
}

function demanderComplement(app, ctx, id, b) {
  const { f, projet } = exigerFiche(app, ctx, id);
  assert(H.estReferentMetier(ctx, projet, f), err.forbidden('Seul le référent métier demande un complément.'));
  assert(['SOUMISE', 'TERMINEE'].includes(f.statut), err.rule('Seule une fiche soumise ou terminée peut faire l’objet d’un complément.'));
  assert(!isBlank(b.commentaire), err.badRequest('Précisez le complément attendu.'));
  const complements = [...(f.complements || []), { date: ctx.now.toISOString(), par: ctx.user.id, commentaire: b.commentaire }];
  app.store.update('fiches', id, { statut: 'EN_COURS', complements, historique: [...(f.historique || []), { date: ctx.now.toISOString(), par: ctx.user.id, action: 'COMPLEMENT', detail: b.commentaire }] }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, entite: 'fiche', entiteId: id, action: 'COMPLEMENT', libelle: `Complément demandé sur la fiche ${R.TYPES_FICHE[f.type]} (remise en cours)`, avant: { statut: f.statut }, apres: { statut: 'EN_COURS', commentaire: b.commentaire } });
  app.notifier(ctx, [f.proprietaireId], `Complément demandé sur la fiche ${R.TYPES_FICHE[f.type]} (${projet.id}) : ${b.commentaire.slice(0, 80)}`, `#/fiches/${id}`);
  return vueFiche(app, ctx, id);
}

/** Synthèse : « Faite » = Terminée ; Non applicable et À qualifier ont leurs compteurs propres. */
function synthese(list) {
  const out = { total: list.length, faites: 0, pasFaites: 0, aQualifier: 0, nonApplicables: 0 };
  for (const f of list) {
    if (f.statut === 'TERMINEE') out.faites++;
    else if (f.statut === 'NON_APPLICABLE') out.nonApplicables++;
    else if (f.statut === 'A_QUALIFIER') out.aQualifier++;
    else out.pasFaites++;
  }
  out.applicables = out.total - out.nonApplicables;
  out.taux = out.applicables ? Math.round((out.faites / out.applicables) * 1000) / 10 : null;
  out.libelleTaux = out.applicables ? `${String(out.taux).replace('.', ',')} %` : 'Sans objet';
  return out;
}

function majQuestionnaireSbd(app, ctx, b) {
  assert(H.has(ctx, 'SSI', 'ADMIN'), err.forbidden('La SSI maintient le questionnaire SBD.'));
  const questions = (b.questions || []).filter((q) => !isBlank(q.libelle)).map((q, i) => ({ id: q.id || `SBD-${String(i + 1).padStart(2, '0')}`, theme: q.theme || 'Général', libelle: q.libelle.trim() }));
  assert(questions.length, err.badRequest('Le questionnaire doit contenir au moins une question.'));
  const p = app.params;
  const q = { version: (p.questionnaireSbd.version || 0) + 1, majLe: ctx.today, majPar: ctx.user.id, questions };
  app.store.update('parametres', 'GLOBAL', { questionnaireSbd: q }, meta(ctx));
  app.log(ctx, { entite: 'parametres', entiteId: 'questionnaireSbd', action: 'QUESTIONNAIRE', libelle: `Questionnaire SBD v${q.version} publié (${questions.length} questions)`, avant: { version: p.questionnaireSbd.version }, apres: { version: q.version }, sensible: true });
  return q;
}

module.exports = { donneesInitiales, masquerDpo, ecartSla, champsManquants, vueFicheResume, vueFiche, creerFiche, modifierFiche, changerStatut, demanderComplement, synthese, majQuestionnaireSbd, fmtDate };
