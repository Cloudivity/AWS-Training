'use strict';
/**
 * Connecteur de l'assistant IA en ligne (facultatif) : Claude, via le SDK officiel Anthropic.
 *
 * - Désactivé par défaut ; activable seulement avec un consentement explicite (Paramètres).
 * - Clé : celle saisie dans Paramètres (stockée chiffrée), sinon les identifiants Anthropic du
 *   poste (variable ANTHROPIC_API_KEY ou profil « ant auth login »).
 * - Seul un contexte minimal est transmis (objectif, activité, durée) ; jamais le journal.
 * - En cas d'échec, l'appelant utilise le moteur local hors connexion.
 */

const MODELES = [
  { id: 'claude-opus-5-5', libelle: 'Claude Opus 5.5 (recommandé)' },
  { id: 'claude-sonnet-5-5', libelle: 'Claude Sonnet 5.5' },
  { id: 'claude-haiku-5-5', libelle: 'Claude Haiku 5.5' },
];
// Modèles acceptant le repli automatique côté serveur en cas de refus.
const AVEC_REPLI = new Set(['claude-opus-5-5', 'claude-sonnet-5-5']);

let sdk;
function chargerSdk() {
  if (sdk === undefined) {
    try { sdk = require('@anthropic-ai/sdk'); } catch { sdk = null; }
  }
  return sdk;
}

function disponible() {
  return !!chargerSdk();
}

function messageErreur(e, A) {
  if (A && e instanceof A.AuthenticationError) return 'clé API refusée';
  if (A && e instanceof A.PermissionDeniedError) return 'accès refusé pour ce modèle';
  if (A && e instanceof A.RateLimitError) return 'limite d’utilisation atteinte, réessayez plus tard';
  if (A && e instanceof A.APIConnectionTimeoutError) return 'délai dépassé';
  if (A && e instanceof A.APIConnectionError) return 'pas de connexion au service';
  if (A && e instanceof A.APIError) return `erreur du service (${e.status || 'inconnue'})`;
  if (A && A.CredentialsError && e instanceof A.CredentialsError) return 'identifiants Anthropic introuvables : saisissez une clé API';
  if (A && e instanceof A.AnthropicError && /api ?key|auth/i.test(e.message || '')) return 'identifiants Anthropic introuvables : saisissez une clé API';
  return e.message || 'erreur inconnue';
}

/** Envoie une demande courte et renvoie le texte de la réponse. */
async function demander(app, { systeme, message, maxTokens = 2048 }) {
  const A = chargerSdk();
  if (!A) throw new Error('module IA non installé');
  const ia = (app.params().coach || {}).ia || {};
  if (!ia.active || !ia.consentement) throw new Error('assistant IA non activé');
  const Anthropic = A.default || A.Anthropic || A;
  const options = { timeout: 30000, maxRetries: 1 };
  if (ia.cle) options.apiKey = ia.cle;
  const modele = MODELES.some((m) => m.id === ia.modele) ? ia.modele : 'claude-opus-5-5';
  try {
    const client = new Anthropic(options);
    const requete = {
      model: modele,
      max_tokens: maxTokens,
      output_config: { effort: 'low' },
      system: systeme,
      messages: [{ role: 'user', content: message }],
    };
    if (AVEC_REPLI.has(modele)) {
      requete.betas = ['server-side-fallback-2026-07-01'];
      requete.fallbacks = 'default';
    }
    const reponse = await client.beta.messages.create(requete);
    if (reponse.stop_reason === 'refusal') throw new Error('demande déclinée par le modèle');
    const texte = reponse.content.filter((b) => b.type === 'text').map((b) => b.text).join('').trim();
    if (!texte) throw new Error('réponse vide');
    return texte;
  } catch (e) {
    throw new Error(messageErreur(e, A));
  }
}

module.exports = { MODELES, disponible, demander };
