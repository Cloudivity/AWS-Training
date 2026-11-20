'use strict';
/**
 * Service de messagerie simulé : boîte d'envoi persistée, idempotence
 * (une relance n'envoie jamais de doublon), simulation de panne et export .eml.
 */
const { fmtDateTime } = require('../core/util');

function destinataire(app, personneId, role) {
  const p = app.personne(personneId);
  return p ? { personneId, nom: `${p.prenom} ${p.nom}`, email: p.email, role: role || null } : null;
}

/**
 * @param {object} m { cle, type, objet, corps, a, cc, informes, projetId, datId, demandeId, seanceId, ics }
 *   a / cc / informes : [{ personneId?, nom, email, role? }]
 */
function envoyer(app, ctx, m) {
  const s = app.store;
  const meta = { now: ctx.now, by: ctx.user.id };
  if (m.cle) {
    const deja = s.find('courriels', (c) => c.cle === m.cle && c.statut === 'ENVOYE');
    if (deja) return { ok: true, doublon: true, courriel: deja };
  }
  const echecPrecedent = m.cle ? s.find('courriels', (c) => c.cle === m.cle && c.statut === 'ECHEC') : null;
  const contenu = {
    cle: m.cle || null,
    type: m.type,
    de: { nom: 'ArchiTASC', email: 'no-reply@architasc.example' },
    a: m.a || [],
    cc: m.cc || [],
    informes: m.informes || [],
    objet: m.objet,
    corps: m.corps,
    ics: m.ics || null,
    projetId: m.projetId || null,
    datId: m.datId || null,
    demandeId: m.demandeId || null,
    seanceId: m.seanceId || null,
    expediteurId: ctx.user.id,
  };

  if (app.params.simulation && app.params.simulation.echecCourriel) {
    const erreur = 'Serveur de messagerie indisponible (incident simulé depuis l’administration).';
    let courriel;
    if (echecPrecedent) {
      courriel = s.update('courriels', echecPrecedent.id, { tentatives: (echecPrecedent.tentatives || 1) + 1, derniereErreur: erreur, dateTentative: ctx.now.toISOString() }, meta).apres;
    } else {
      courriel = s.insert('courriels', { ...contenu, statut: 'ECHEC', tentatives: 1, derniereErreur: erreur, dateTentative: ctx.now.toISOString(), dateEnvoi: null }, meta);
    }
    app.log(ctx, { projetId: m.projetId, datId: m.datId, entite: 'courriel', entiteId: courriel.id, action: 'ECHEC_ENVOI', libelle: `Échec d'envoi : ${m.objet}`, apres: { erreur } });
    return { ok: false, erreur, courriel };
  }

  let courriel;
  if (echecPrecedent) {
    courriel = s.update('courriels', echecPrecedent.id, { ...contenu, statut: 'ENVOYE', tentatives: (echecPrecedent.tentatives || 1) + 1, derniereErreur: null, dateEnvoi: ctx.now.toISOString() }, meta).apres;
  } else {
    courriel = s.insert('courriels', { ...contenu, statut: 'ENVOYE', tentatives: 1, dateEnvoi: ctx.now.toISOString() }, meta);
  }
  const internes = [...contenu.a, ...contenu.cc, ...contenu.informes].map((d) => d.personneId).filter(Boolean);
  app.notifier(ctx, internes.filter((id) => id !== ctx.user.id), `Courriel : ${m.objet}`, `#/courriels/${courriel.id}`, `mail:${courriel.id}`);
  app.log(ctx, { projetId: m.projetId, datId: m.datId, entite: 'courriel', entiteId: courriel.id, action: 'ENVOI', libelle: `Courriel envoyé : ${m.objet}`, apres: { destinataires: internes.length + contenu.a.filter((d) => !d.personneId).length } });
  return { ok: true, courriel };
}

function encodeHeader(s) {
  return /^[\x20-\x7e]*$/.test(s) ? s : `=?UTF-8?B?${Buffer.from(s, 'utf8').toString('base64')}?=`;
}
const addr = (d) => `${encodeHeader(d.nom || d.email)} <${d.email}>`;

function eml(c) {
  const boundary = `----architasc-${c.id}`;
  const lines = [
    `From: ${addr(c.de)}`,
    `To: ${c.a.map(addr).join(', ')}`,
  ];
  const cc = [...(c.cc || []), ...(c.informes || [])];
  if (cc.length) lines.push(`Cc: ${cc.map(addr).join(', ')}`);
  lines.push(`Subject: ${encodeHeader(c.objet)}`);
  lines.push(`Date: ${new Date(c.dateEnvoi || c._cree).toUTCString()}`);
  lines.push(`Message-ID: <${c.id}@architasc.example>`);
  lines.push('MIME-Version: 1.0');
  if (c.ics) {
    lines.push(`Content-Type: multipart/mixed; boundary="${boundary}"`, '', `--${boundary}`,
      'Content-Type: text/plain; charset=UTF-8', 'Content-Transfer-Encoding: 8bit', '', c.corps, '',
      `--${boundary}`, `Content-Type: text/calendar; method=${c.ics.includes('METHOD:CANCEL') ? 'CANCEL' : 'REQUEST'}; charset=UTF-8; name="invitation.ics"`,
      'Content-Disposition: attachment; filename="invitation.ics"', '', c.ics, `--${boundary}--`, '');
  } else {
    lines.push('Content-Type: text/plain; charset=UTF-8', 'Content-Transfer-Encoding: 8bit', '', c.corps, '');
  }
  return lines.join('\r\n');
}

function resume(app, c) {
  return {
    id: c.id, type: c.type, objet: c.objet, statut: c.statut, dateEnvoi: c.dateEnvoi, dateTentative: c.dateTentative,
    tentatives: c.tentatives, derniereErreur: c.derniereErreur, projetId: c.projetId, demandeId: c.demandeId,
    expediteur: app.nom(c.expediteurId), nbDestinataires: (c.a || []).length + (c.cc || []).length + (c.informes || []).length,
    libelleDate: fmtDateTime(c.dateEnvoi || c.dateTentative || c._cree),
  };
}

module.exports = { envoyer, eml, destinataire, resume };
