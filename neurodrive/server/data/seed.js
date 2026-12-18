'use strict';
/**
 * Données initiales.
 *  - base : référentiel des services AWS, catalogue de formations (exemple à adapter à vos
 *    inscriptions réelles), objectifs, cartes de révision — sans aucun historique ;
 *  - demo : la base + cinq semaines d'historique fictif (sessions, démarches, révisions…),
 *    avec des dates calculées par rapport au jour courant.
 * Les cartes de révision sont livrées « à vérifier » : chacune pointe vers la documentation officielle.
 */
const { isoDate, addDays, id: nouvelId, lundi, normalize } = require('../core/util');
const { BAREME_DEFAUT, LIBELLES_POINTS, DIMENSIONS } = require('../domain/referentiel');

const SERVICES = [
  ['ec2', 'Amazon EC2', 'compute', 'https://docs.aws.amazon.com/ec2/', []],
  ['auto-scaling', 'Amazon EC2 Auto Scaling', 'compute', 'https://docs.aws.amazon.com/autoscaling/', ['autoscaling', 'auto scaling', 'asg']],
  ['elb', 'Elastic Load Balancing', 'compute', 'https://docs.aws.amazon.com/elasticloadbalancing/', ['alb', 'nlb', 'load balancer', 'equilibreur de charge']],
  ['ecs', 'Amazon ECS', 'compute', 'https://docs.aws.amazon.com/ecs/', ['fargate']],
  ['eks', 'Amazon EKS', 'compute', 'https://docs.aws.amazon.com/eks/', ['kubernetes']],
  ['ebs', 'Amazon EBS', 'storage', 'https://docs.aws.amazon.com/ebs/', ['elastic block store']],
  ['efs', 'Amazon EFS', 'storage', 'https://docs.aws.amazon.com/efs/', ['elastic file system']],
  ['s3', 'Amazon S3', 'storage', 'https://docs.aws.amazon.com/s3/', ['simple storage service', 'glacier']],
  ['fsx', 'Amazon FSx', 'storage', 'https://docs.aws.amazon.com/fsx/', []],
  ['storage-gateway', 'AWS Storage Gateway', 'storage', 'https://docs.aws.amazon.com/storagegateway/', []],
  ['vpc', 'Amazon VPC', 'networking', 'https://docs.aws.amazon.com/vpc/', ['peering']],
  ['transit-gateway', 'AWS Transit Gateway', 'networking', 'https://docs.aws.amazon.com/vpc/latest/tgw/', ['tgw']],
  ['direct-connect', 'AWS Direct Connect', 'networking', 'https://docs.aws.amazon.com/directconnect/', ['dx']],
  ['privatelink', 'AWS PrivateLink', 'networking', 'https://docs.aws.amazon.com/vpc/latest/privatelink/', ['vpc endpoint', 'endpoint']],
  ['route53', 'Amazon Route 53', 'networking', 'https://docs.aws.amazon.com/route53/', ['route 53']],
  ['cloudfront', 'Amazon CloudFront', 'networking', 'https://docs.aws.amazon.com/cloudfront/', []],
  ['iam', 'AWS IAM', 'iam', 'https://docs.aws.amazon.com/iam/', []],
  ['organizations', 'AWS Organizations', 'iam', 'https://docs.aws.amazon.com/organizations/', ['scp']],
  ['iam-identity-center', 'AWS IAM Identity Center', 'iam', 'https://docs.aws.amazon.com/singlesignon/', ['identity center', 'sso']],
  ['kms', 'AWS KMS', 'iam', 'https://docs.aws.amazon.com/kms/', ['key management service']],
  ['rds', 'Amazon RDS', 'databases', 'https://docs.aws.amazon.com/rds/', []],
  ['aurora', 'Amazon Aurora', 'databases', 'https://docs.aws.amazon.com/AmazonRDS/latest/AuroraUserGuide/', []],
  ['dynamodb', 'Amazon DynamoDB', 'databases', 'https://docs.aws.amazon.com/dynamodb/', []],
  ['elasticache', 'Amazon ElastiCache', 'databases', 'https://docs.aws.amazon.com/elasticache/', ['redis', 'memcached']],
  ['lambda', 'AWS Lambda', 'serverless', 'https://docs.aws.amazon.com/lambda/', []],
  ['api-gateway', 'Amazon API Gateway', 'serverless', 'https://docs.aws.amazon.com/apigateway/', ['api gateway']],
  ['sqs', 'Amazon SQS', 'serverless', 'https://docs.aws.amazon.com/sqs/', []],
  ['sns', 'Amazon SNS', 'serverless', 'https://docs.aws.amazon.com/sns/', []],
  ['step-functions', 'AWS Step Functions', 'serverless', 'https://docs.aws.amazon.com/step-functions/', ['step functions']],
  ['eventbridge', 'Amazon EventBridge', 'serverless', 'https://docs.aws.amazon.com/eventbridge/', []],
  ['strategies-dr', 'Stratégies de reprise (DR)', 'dr', 'https://docs.aws.amazon.com/whitepapers/latest/disaster-recovery-workloads-on-aws/disaster-recovery-workloads-on-aws.html', ['pilot light', 'warm standby', 'disaster recovery', 'reprise apres sinistre']],
  ['aws-backup', 'AWS Backup', 'dr', 'https://docs.aws.amazon.com/aws-backup/', []],
  ['drs', 'AWS Elastic Disaster Recovery', 'dr', 'https://docs.aws.amazon.com/drs/', ['elastic disaster recovery']],
  ['cost-explorer', 'AWS Cost Explorer', 'couts', 'https://docs.aws.amazon.com/cost-management/', ['cost explorer']],
  ['savings-plans', 'Savings Plans', 'couts', 'https://docs.aws.amazon.com/savingsplans/', ['savings plan', 'reserved instances']],
  ['budgets', 'AWS Budgets', 'couts', 'https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-managing-costs.html', []],
];

const C = (titre, type, dureeMin, services = [], extra = {}) => ({ titre, type, dureeMin, services, ...extra });

const FORMATIONS = [
  {
    cle: 'maarek', titre: 'Ultimate AWS Certified Solutions Architect Professional', formateur: 'Stéphane Maarek', plateforme: 'Udemy', role: 'principal',
    url: 'https://www.udemy.com/home/my-courses/learning/', bureauVirtuel: { numero: 2, nom: 'AWS – Formation' },
    ressources: [{ type: 'lien', libelle: 'Udemy — mes formations', cible: 'https://www.udemy.com/home/my-courses/learning/', auto: true }],
    chapitres: [
      C('Introduction et méthode d’examen', 'video', 12),
      C('Identité et fédération : IAM avancé', 'video', 34, ['iam']),
      C('AWS Organizations et SCP', 'video', 26, ['organizations', 'iam']),
      C('IAM Identity Center et fédération', 'video', 18, ['iam-identity-center']),
      C('Sécurité : KMS et chiffrement', 'video', 28, ['kms']),
      C('Compute : EC2 et groupes de placement', 'video', 30, ['ec2']),
      C('Auto Scaling et Elastic Load Balancing', 'video', 32, ['auto-scaling', 'elb']),
      C('Amazon EBS — Volumes et performances', 'video', 22, ['ebs']),
      C('Amazon EFS — Architecture', 'video', 18, ['efs']),
      C('Amazon S3 — Classes de stockage et cycle de vie', 'video', 26, ['s3']),
      C('Amazon S3 — Sécurité et réplication', 'video', 24, ['s3', 'kms']),
      C('Amazon FSx et Storage Gateway', 'video', 20, ['fsx', 'storage-gateway']),
      C('Quiz — Stockage', 'quiz', 10, ['ebs', 'efs', 's3', 'fsx']),
      C('Caching : CloudFront et ElastiCache', 'video', 28, ['cloudfront', 'elasticache']),
      C('Bases de données : RDS et Aurora', 'video', 34, ['rds', 'aurora']),
      C('DynamoDB avancé', 'video', 26, ['dynamodb']),
      C('Communication entre services : SQS, SNS, EventBridge', 'video', 30, ['sqs', 'sns', 'eventbridge']),
      C('Serverless : Lambda, API Gateway, Step Functions', 'video', 36, ['lambda', 'api-gateway', 'step-functions']),
      C('Réseau : VPC avancé', 'video', 38, ['vpc']),
      C('Transit Gateway, PrivateLink et Direct Connect', 'video', 40, ['transit-gateway', 'privatelink', 'direct-connect']),
      C('Route 53 et résolution DNS hybride', 'video', 22, ['route53']),
      C('Reprise après sinistre : stratégies et AWS Backup', 'video', 30, ['strategies-dr', 'aws-backup', 'drs']),
      C('Optimisation des coûts', 'video', 24, ['cost-explorer', 'savings-plans', 'budgets']),
      C('Quiz — Réseau et reprise après sinistre', 'quiz', 15, ['vpc', 'transit-gateway', 'direct-connect', 'strategies-dr']),
    ],
  },
  {
    cle: 'cantrill', titre: 'AWS Certified Solutions Architect – Professional', formateur: 'Adrian Cantrill', plateforme: 'learn.cantrill.io', role: 'complement',
    url: 'https://learn.cantrill.io/', bureauVirtuel: { numero: 3, nom: 'AWS – Labs' },
    ressources: [{ type: 'lien', libelle: 'learn.cantrill.io', cible: 'https://learn.cantrill.io/', auto: true }, { type: 'lien', libelle: 'Console AWS (compte de test)', cible: 'https://console.aws.amazon.com/', auto: true }],
    chapitres: [
      C('Organizations et SCP — approfondissement', 'video', 35, ['organizations']),
      C('[DEMO] Organisation multi-comptes', 'lab', 45, ['organizations', 'iam']),
      C('EFS — approfondissement', 'video', 20, ['efs']),
      C('[DEMO] EFS monté sur plusieurs instances', 'lab', 30, ['efs', 'ec2']),
      C('Réseau hybride et Direct Connect', 'video', 40, ['direct-connect', 'vpc']),
      C('[DEMO] VPC peering et Transit Gateway', 'lab', 60, ['transit-gateway', 'vpc']),
      C('S3 — réplication et chiffrement', 'video', 30, ['s3', 'kms']),
      C('[DEMO] Aurora Global Database', 'lab', 45, ['aurora']),
      C('[DEMO] Veilleuse (pilot light) multirégion', 'lab', 60, ['strategies-dr', 'route53']),
    ],
  },
  {
    cle: 'neal', titre: 'AWS Solutions Architect Professional — Practice Tests', formateur: 'Neal Davis', plateforme: 'Digital Cloud Training', role: 'complement',
    url: 'https://digitalcloud.training/', ressources: [],
    chapitres: [
      C('Examen blanc 1', 'examen', 180),
      C('Examen blanc 2', 'examen', 180),
      C('Examen blanc 3', 'examen', 180),
      C('Fiches de révision — Réseau', 'lecture', 30, ['vpc', 'transit-gateway', 'direct-connect']),
    ],
  },
  {
    cle: 'whizlabs', titre: 'SAP-C02 — Labs et tests', formateur: 'Whizlabs', plateforme: 'Whizlabs', role: 'complement',
    url: 'https://www.whizlabs.com/', ressources: [],
    chapitres: [
      C('Lab — Réplication S3 entre régions', 'lab', 40, ['s3']),
      C('Lab — RDS Multi-AZ et réplica en lecture', 'lab', 40, ['rds']),
      C('Lab — Lambda et API Gateway', 'lab', 35, ['lambda', 'api-gateway']),
      C('Test par domaine — Sécurité', 'quiz', 30, ['iam', 'kms', 'organizations']),
    ],
  },
  {
    cle: 'acg', titre: 'AWS Certified Solutions Architect – Professional', formateur: 'A Cloud Guru', plateforme: 'Pluralsight / A Cloud Guru', role: 'reserve',
    url: 'https://learn.acloud.guru/', ressources: [],
    chapitres: [
      C('Stockage : EBS, EFS, S3', 'video', 40, ['ebs', 'efs', 's3']),
      C('Réseau hybride', 'video', 45, ['direct-connect', 'vpc']),
      C('Hands-on lab — points de terminaison VPC', 'lab', 30, ['privatelink', 'vpc']),
    ],
  },
  {
    cle: 'skillbuilder', titre: 'Exam Prep — AWS Certified Solutions Architect – Professional', formateur: 'AWS Training and Certification', plateforme: 'AWS Skill Builder', role: 'complement',
    url: 'https://skillbuilder.aws/', ressources: [],
    chapitres: [
      C('Exam Prep — Domaine 1 : complexité organisationnelle', 'video', 45, ['organizations', 'iam', 'transit-gateway']),
      C('Exam Prep — Domaine 2 : conception de nouvelles solutions', 'video', 45, []),
      C('Questions officielles d’entraînement', 'quiz', 40, []),
    ],
  },
  {
    cle: 'pluralsight', titre: 'AWS Networking Deep Dive', formateur: 'Pluralsight', plateforme: 'Pluralsight', role: 'reserve',
    url: 'https://app.pluralsight.com/', ressources: [],
    chapitres: [
      C('Modèles de conception VPC', 'video', 35, ['vpc', 'transit-gateway']),
      C('Connectivité hybride', 'video', 30, ['direct-connect']),
    ],
  },
  {
    cle: 'doc', titre: 'Documentation et livres blancs AWS', formateur: 'AWS', plateforme: 'Documentation AWS', role: 'reserve',
    url: 'https://docs.aws.amazon.com/', ressources: [],
    chapitres: [
      C('Livre blanc — Disaster Recovery of Workloads on AWS', 'lecture', 40, ['strategies-dr'], { lien: 'https://docs.aws.amazon.com/whitepapers/latest/disaster-recovery-workloads-on-aws/disaster-recovery-workloads-on-aws.html' }),
      C('Well-Architected — pilier Fiabilité', 'lecture', 45, ['strategies-dr'], { lien: 'https://docs.aws.amazon.com/wellarchitected/latest/reliability-pillar/welcome.html' }),
      C('Guide Amazon EFS — performances', 'lecture', 20, ['efs'], { lien: 'https://docs.aws.amazon.com/efs/latest/ug/performance.html' }),
      C('Guide Transit Gateway — bonnes pratiques de conception', 'lecture', 25, ['transit-gateway'], { lien: 'https://docs.aws.amazon.com/vpc/latest/tgw/' }),
    ],
  },
];

// Labs pratiques (section Labs) : lien, plateforme, durée, services, environnement, nettoyage.
const LABS = [
  {
    titre: 'Architecture 3 tiers multi-AZ', plateforme: 'Console AWS', formateur: 'Moi', url: 'https://console.aws.amazon.com/',
    dureeMin: 90, niveau: 'intermediaire', environnement: 'compte', cout: 'Moins de 1 € si tout est supprimé le jour même',
    services: ['vpc', 'elb', 'auto-scaling', 'rds'],
    description: 'Construire un VPC sur deux zones, un Application Load Balancer, un groupe Auto Scaling et une base RDS Multi-AZ.',
    nettoyage: 'Supprimer la pile ou, à la main : groupe Auto Scaling, ALB, base RDS (sans instantané final), passerelles NAT, adresses IP élastiques, VPC.',
    bureauVirtuel: { numero: 3, nom: 'AWS – Labs' },
    ressources: [{ type: 'lien', libelle: 'Console AWS', cible: 'https://console.aws.amazon.com/', auto: true }],
  },
  {
    titre: 'Points de terminaison passerelle S3 et DynamoDB', plateforme: 'Console AWS', formateur: 'Moi', url: 'https://console.aws.amazon.com/vpc/',
    dureeMin: 30, niveau: 'intermediaire', environnement: 'compte', cout: 'Gratuit (points de terminaison passerelle)',
    services: ['privatelink', 's3', 'dynamodb', 'vpc'],
    description: 'Accéder à S3 et DynamoDB depuis un sous-réseau privé sans passerelle NAT, avec une stratégie de point de terminaison.',
    nettoyage: 'Supprimer les points de terminaison, l’instance de test et le compartiment S3 de test.',
  },
  {
    titre: 'Tester une restauration avec AWS Backup', plateforme: 'Console AWS', formateur: 'Moi', url: 'https://console.aws.amazon.com/backup/',
    dureeMin: 45, niveau: 'debutant', environnement: 'compte', cout: 'Quelques centimes (stockage des points de récupération)',
    services: ['aws-backup', 'ebs'],
    description: 'Créer un plan de sauvegarde, lancer une sauvegarde à la demande d’un volume EBS puis restaurer et vérifier les données.',
    nettoyage: 'Supprimer le volume restauré, les points de récupération et le coffre de sauvegarde de test.',
  },
  {
    titre: 'Workshop — Transit Gateway et connectivité hybride', plateforme: 'AWS Workshop Studio', formateur: 'AWS', url: 'https://catalog.workshops.aws/',
    dureeMin: 120, niveau: 'avance', environnement: 'sandbox', cout: 'Inclus (compte temporaire d’événement) ; sinon facturé dans votre compte',
    services: ['transit-gateway', 'vpc', 'direct-connect'],
    description: 'Relier plusieurs VPC et un site simulé sur site par Transit Gateway, tables de routage et attachements VPN.',
  },
  {
    titre: 'Lab guidé — Stratégies de reprise après sinistre', plateforme: 'AWS Skill Builder', formateur: 'AWS Training and Certification', url: 'https://skillbuilder.aws/',
    dureeMin: 60, niveau: 'avance', environnement: 'sandbox', cout: 'Inclus dans l’abonnement Skill Builder',
    services: ['strategies-dr', 'route53', 'aws-backup'],
    description: 'Comparer sauvegarde-restauration, veilleuse et warm standby ; basculer le trafic avec Route 53.',
  },
];

// [service, dimension, question, réponse]
const CARTES = [
  ['ebs', 'performances', 'Amazon EBS gp3 : quelles performances de base, quelle que soit la taille du volume ?', '3 000 IOPS et 125 Mio/s de base. IOPS et débit se provisionnent séparément de la capacité.'],
  ['ebs', 'hauteDisponibilite', 'EBS Multi-Attach : quels volumes, et quelle contrainte de zone ?', 'Volumes SSD à IOPS provisionnées (io1/io2), attachés à des instances Nitro de la même zone de disponibilité.'],
  ['ebs', 'hauteDisponibilite', 'Un volume EBS est-il répliqué entre zones de disponibilité ?', 'Non : il est répliqué dans sa zone uniquement. Pour une autre zone ou région : snapshots (copiables entre régions).'],
  ['efs', 'principes', 'Quel protocole Amazon EFS utilise-t-il ?', 'NFS (versions 4.0 et 4.1), pour des clients Linux.'],
  ['efs', 'performances', 'Amazon EFS : quels modes de débit ?', 'Elastic (recommandé par défaut), Provisioned et Bursting.'],
  ['efs', 'hauteDisponibilite', 'Comment rendre un système EFS accessible depuis plusieurs zones d’un VPC ?', 'Créer une cible de montage (mount target) dans chaque zone de disponibilité ; chaque instance monte la cible de sa zone.'],
  ['efs', 'patterns', 'Partage de fichiers pour des serveurs Windows (SMB) : EFS convient-il ?', 'Non : EFS est un système NFS pour Linux. Pour SMB / Windows : Amazon FSx for Windows File Server.'],
  ['s3', 'hauteDisponibilite', 'Quelle durabilité Amazon S3 vise-t-il pour les objets ?', '99,999999999 % (11 neuf) sur une année.'],
  ['s3', 'principes', 'Quel modèle de cohérence Amazon S3 offre-t-il ?', 'Cohérence forte en lecture après écriture pour toutes les opérations (PUT, DELETE, LIST), depuis décembre 2020.'],
  ['s3', 'connectivitePrivee', 'S3 depuis un VPC : point de terminaison passerelle ou d’interface ?', 'Passerelle : via la table de routage, sans coût, utilisable depuis le VPC seulement. Interface (PrivateLink) : adresse IP privée, payant, accessible aussi depuis le réseau sur site (VPN, Direct Connect).'],
  ['s3', 'hauteDisponibilite', 'Réplication S3 : quels prérequis ?', 'Gestion des versions activée sur les compartiments source et destination, et un rôle IAM autorisant la réplication.'],
  ['vpc', 'connectivitePrivee', 'Le peering VPC est-il transitif ?', 'Non. Pour relier de nombreux VPC et réseaux sur site en étoile : AWS Transit Gateway.'],
  ['transit-gateway', 'connectivitePrivee', 'Comment relier des Transit Gateways de deux régions ?', 'Par un attachement de peering entre Transit Gateways (inter-régions).'],
  ['direct-connect', 'securite', 'Direct Connect chiffre-t-il le trafic par défaut ?', 'Non. Options : VPN IPsec au-dessus de Direct Connect, ou MACsec sur les connexions dédiées compatibles.'],
  ['direct-connect', 'hauteDisponibilite', 'Haute disponibilité maximale avec Direct Connect ?', 'Des connexions sur au moins deux emplacements Direct Connect distincts (idéalement deux connexions par emplacement), éventuellement un VPN de secours.'],
  ['organizations', 'securite', 'Une SCP accorde-t-elle des permissions ?', 'Non : elle fixe le maximum autorisé dans les comptes membres. Les permissions restent accordées par des politiques IAM.'],
  ['organizations', 'securite', 'Les SCP s’appliquent-elles au compte de gestion ?', 'Non, elles n’affectent pas le compte de gestion (management account).'],
  ['iam', 'securite', 'Évaluation des politiques IAM : qu’est-ce qui l’emporte ?', 'Un refus explicite (Deny) l’emporte toujours ; sans autorisation explicite, l’accès est refusé par défaut.'],
  ['rds', 'hauteDisponibilite', 'RDS Multi-AZ ou réplica en lecture ?', 'Multi-AZ : réplication synchrone vers une instance de secours et basculement automatique (disponibilité). Réplica en lecture : réplication asynchrone pour répartir les lectures.'],
  ['aurora', 'hauteDisponibilite', 'Aurora Global Database : ordres de grandeur du RPO et du RTO ?', 'Réplication inter-régions généralement inférieure à une seconde (RPO de l’ordre de la seconde) ; promotion d’une région secondaire en une minute environ (RTO).'],
  ['dynamodb', 'hauteDisponibilite', 'Que sont les tables globales DynamoDB ?', 'Des tables répliquées sur plusieurs régions, accessibles en écriture dans chacune (multirégion, actif-actif).'],
  ['lambda', 'quotas', 'Durée d’exécution maximale d’une fonction Lambda ?', '15 minutes (900 secondes).'],
  ['sqs', 'quotas', 'SQS : durée de conservation maximale d’un message ?', '14 jours (4 jours par défaut).'],
  ['sqs', 'patterns', 'Quand préférer une file SQS FIFO ?', 'Quand l’ordre et le traitement sans doublon comptent ; le débit est plus limité que celui des files standard.'],
  ['strategies-dr', 'patterns', 'Quatre stratégies de reprise après sinistre, de la moins coûteuse à la plus réactive ?', 'Sauvegarde et restauration ; veilleuse (pilot light) ; reprise à chaud (warm standby) ; multisite actif/actif. Le RPO et le RTO diminuent, le coût augmente.'],
  ['savings-plans', 'principes', 'Quels sont les principaux types de Savings Plans ?', 'Compute Savings Plans (EC2, Fargate, Lambda, toutes familles et régions) et EC2 Instance Savings Plans (une famille dans une région, remise plus forte). D’autres existent pour des services spécifiques.'],
];

// [service, dimension, question, choix, bonne réponse]
const QCM = [
  ['fsx', 'patterns', 'Quel service choisir pour un partage de fichiers SMB destiné à des serveurs Windows ?', ['Amazon EFS', 'Amazon FSx for Windows File Server', 'Amazon S3', 'EBS Multi-Attach'], 1],
  ['transit-gateway', 'patterns', 'Relier 50 VPC et un datacenter en étoile, avec routage transitif : quelle solution ?', ['Peering VPC', 'AWS Transit Gateway', 'Points de terminaison d’interface', 'NAT Gateway'], 1],
  ['strategies-dr', 'patterns', 'RPO de quelques secondes, RTO de quelques minutes, coût maîtrisé : quelle stratégie ?', ['Sauvegarde et restauration', 'Veilleuse (pilot light)', 'Reprise à chaud (warm standby)', 'Multisite actif/actif'], 2],
  ['s3', 'connectivitePrivee', 'Accès privé à S3 depuis un VPC, sans coût supplémentaire, sans besoin d’accès depuis le site : quel choix ?', ['Point de terminaison passerelle', 'Point de terminaison d’interface', 'NAT Gateway', 'Internet Gateway'], 0],
  ['organizations', 'securite', 'Une SCP autorise s3:* pour un compte membre. Quel effet ?', ['Elle accorde S3 à tous les utilisateurs du compte', 'Elle permet que des politiques IAM accordent S3, sans l’accorder elle-même', 'Elle s’applique aussi au compte de gestion', 'Elle remplace les politiques de compartiment'], 1],
  ['lambda', 'quotas', 'Durée maximale d’exécution d’une fonction AWS Lambda ?', ['5 minutes', '15 minutes', '30 minutes', '60 minutes'], 1],
];

const SCENARIOS = [
  ['efs', 'patterns', 'Scénario : une application web Linux sur des instances EC2 réparties sur trois zones doit partager les fichiers téléversés par les utilisateurs. Quelle architecture proposez-vous ?', 'Amazon EFS avec une cible de montage par zone, monté par toutes les instances ; politique de cycle de vie vers la classe Infrequent Access pour les coûts ; sauvegardes avec AWS Backup.'],
  ['direct-connect', 'patterns', 'Scénario : un datacenter exige une liaison privée à haut débit vers AWS, tolérante à la perte d’un site, avec chiffrement. Quelle architecture ?', 'Deux connexions Direct Connect sur deux emplacements distincts ; chiffrement par VPN IPsec au-dessus (ou MACsec si la connexion le permet) ; passerelle Direct Connect et Transit Gateway pour desservir plusieurs VPC et régions.'],
];

/** Générateur pseudo-aléatoire déterministe (démonstration reproductible). */
function alea(graine) {
  let a = graine >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** Référentiel des services AWS (cartographie) : présent quel que soit le mode. */
function vierge(app) {
  const s = app.store;
  const p = app.params();
  p.installeLe = app.maintenant().toISOString();
  for (const [id, nom, domaine, docUrl, alias] of SERVICES) {
    const dims = {};
    for (const d of DIMENSIONS) dims[d.id] = { niveau: 0, note: '' };
    s.insert('services', { id, nom, domaine, docUrl, alias: alias.map(normalize), dimensions: dims });
  }
  return { ids: {} };
}

/** Exemple de départ : parcours AWS SAP, objectifs et cartes, sans historique. */
function base(app) {
  vierge(app);
  const s = app.store;
  const maintenant = app.maintenant();
  const aujourd = isoDate(maintenant);

  const ids = {};
  FORMATIONS.forEach((f, i) => {
    const fid = nouvelId('for_');
    ids[f.cle] = fid;
    s.insert('formations', {
      id: fid, titre: f.titre, formateur: f.formateur, plateforme: f.plateforme, certification: 'AWS Solutions Architect – Professional (SAP-C02)',
      url: f.url, role: f.role, ordre: i + 1, bureauVirtuel: f.bureauVirtuel || null, onenote: '',
      ressources: (f.ressources || []).map((r) => ({ id: nouvelId('res_'), ...r })), notes: 'Exemple de catalogue : adaptez les chapitres et durées à votre inscription.', reprise: null,
      chapitres: f.chapitres.map((c, k) => ({ id: nouvelId('cha_'), ordre: k + 1, lien: '', fichierVideo: '', statut: 'a_faire', termineLe: null, positionSec: 0, notes: '', exercices: '', ...c })),
    });
  });

  const labs = require('../domain/labs');
  for (const l of LABS) {
    const cree = labs.creer(app, { ...l, certification: 'AWS Solutions Architect – Professional (SAP-C02)', notes: 'Exemple de lab : adaptez le lien, la durée et le nettoyage.' });
    ids[`lab:${l.titre}`] = cree.id;
  }

  const dimanche = addDays(lundi(aujourd), 6);
  const vision = s.insert('objectifs', { id: nouvelId('obj_'), titre: 'Devenir architecte multicloud', niveau: 'vision', parentId: null, priorite: 1, statut: 'actif', principal: false, benefices: 'Concevoir des architectures solides et choisir les bons services avec assurance.\nGagner en autonomie et en crédibilité sur les projets Cloud.', criteres: 'Pouvoir défendre un choix d’architecture sur AWS et un second cloud.', echeance: '', prerequis: [], formationIds: [] });
  const sap = s.insert('objectifs', { id: nouvelId('obj_'), titre: 'Obtenir AWS Solutions Architect Professional', niveau: 'certification', parentId: vision.id, priorite: 1, statut: 'actif', principal: true, benefices: 'Valider un niveau d’architecte reconnu et structurer mes connaissances AWS.', criteres: 'Au moins 80 % sur deux examens blancs consécutifs, puis réussite à l’examen SAP-C02.', echeance: addDays(aujourd, 150), prerequis: ['Niveau Solutions Architect – Associate (ou équivalent)', 'Compte AWS de test avec alerte de budget'], formationIds: [ids.maarek, ids.cantrill, ids.neal, ids.whizlabs, ids.skillbuilder], volumeEstimeH: 150 });
  s.insert('objectifs', { id: nouvelId('obj_'), titre: 'Certification Azure ou Google Cloud (plus tard)', niveau: 'certification', parentId: vision.id, priorite: 3, statut: 'en_pause', principal: false, benefices: 'Compléter le profil multicloud.', criteres: '', echeance: '', prerequis: ['AWS SAP obtenue'], formationIds: [], volumeEstimeH: 100 });
  const patterns = s.insert('objectifs', { id: nouvelId('obj_'), titre: 'Maîtriser les patterns d’architecture AWS', niveau: 'competence', parentId: sap.id, priorite: 1, statut: 'actif', principal: false, benefices: 'Savoir quand et pourquoi choisir un service.', criteres: 'Expliquer un pattern de référence pour chacun des huit domaines.', echeance: addDays(aujourd, 120), prerequis: [], formationIds: [] });
  const semaine = s.insert('objectifs', { id: nouvelId('obj_'), titre: 'Étudier EBS, EFS et S3 cette semaine', niveau: 'semaine', parentId: patterns.id, priorite: 1, statut: 'actif', principal: false, benefices: '', criteres: 'Chapitres EBS, EFS et S3 vus, quiz Stockage réalisé.', echeance: dimanche, prerequis: [], formationIds: [], avancementManuel: 0 });
  s.insert('objectifs', { id: nouvelId('obj_'), titre: 'Suivre une vidéo aujourd’hui', niveau: 'jour', parentId: semaine.id, priorite: 1, statut: 'actif', principal: false, benefices: '', criteres: 'Une vidéo lancée, même partiellement.', echeance: aujourd, prerequis: [], formationIds: [], avancementManuel: 0 });

  const revisions = require('../domain/revisions');
  const src = { saisie: false, fiche: 'Cartes de départ NeuroDrive' };
  for (const [serviceId, dimension, question, reponse] of CARTES) revisions.creerCarte(app, { type: 'carte', serviceId, dimension, question, reponse, source: src });
  for (const [serviceId, dimension, question, choix, bonne] of QCM) revisions.creerCarte(app, { type: 'qcm', serviceId, dimension, question, reponse: choix[bonne], choix, bonne, source: src });
  for (const [serviceId, dimension, question, reponse] of SCENARIOS) revisions.creerCarte(app, { type: 'scenario', serviceId, dimension, question, reponse, source: src });
  return { ids };
}

/** Historique de démonstration sur cinq semaines. */
function demo(app) {
  const { ids } = base(app);
  const s = app.store;
  const rnd = alea(20261217);
  const maintenant = app.maintenant();
  const aujourd = isoDate(maintenant);
  const p = app.params();
  if (!p.profil.prenom) p.profil.prenom = 'Alex';
  p.installeLe = new Date(maintenant.getTime() - 36 * 86400000).toISOString();
  const bareme = { ...BAREME_DEFAUT, ...(p.points.bareme || {}) };
  const pt = (date, action, detail, cle) => s.insert('points', { date, action, points: bareme[action], libelle: LIBELLES_POINTS[action], detail, cle });

  const formation = (cle) => s.get('formations', ids[cle]);
  const maarek = formation('maarek');
  const chapitresMaarek = maarek.chapitres;
  const sequence = [
    ...chapitresMaarek.slice(0, 8).map((c) => ({ f: maarek, c })),
    { f: formation('cantrill'), c: formation('cantrill').chapitres[0] },
    { f: formation('cantrill'), c: formation('cantrill').chapitres[1] },
    { f: formation('cantrill'), c: formation('cantrill').chapitres[2] },
    { f: formation('whizlabs'), c: formation('whizlabs').chapitres[0] },
    { f: formation('neal'), c: formation('neal').chapitres[0] },
  ];
  // Ordre de passage : on intercale les compléments dans le temps
  const ordre = [0, 1, 2, 8, 3, 4, 9, 5, 10, 6, 11, 7, 12];
  let idx = 0;
  let resteChapitre = null;
  const modes = ['classique', 'classique', 'classique', 'leger', 'approfondi', 'energieFaible', 'activation'];
  const origines = ['accueil', 'accueil', 'accueil', 'planning', 'blocage', 'flottant', 'accueil'];
  const sessions = [];
  const derniereSemaineInterruption = [16, 15, 14]; // jours sans session (interruption puis reprise)

  for (let j = 35; j >= 1; j--) {
    const date = addDays(aujourd, -j);
    const jour = new Date(`${date}T12:00:00`).getDay();
    if (derniereSemaineInterruption.includes(j)) continue;
    if (rnd() < (jour === 0 ? 0.45 : 0.22)) continue;
    const nb = jour === 6 && rnd() < 0.5 ? 2 : 1;
    for (let k = 0; k < nb; k++) {
      const mode = modes[Math.floor(rnd() * modes.length)];
      const origine = mode === 'activation' ? (rnd() < 0.5 ? 'blocage' : 'flottant') : origines[Math.floor(rnd() * origines.length)];
      const heure = jour === 6 || jour === 0 ? (k === 0 ? 9 + Math.floor(rnd() * 3) : 15 + Math.floor(rnd() * 2)) : (rnd() < 0.15 ? 7 : 18 + Math.floor(rnd() * 3));
      const debut = new Date(`${date}T${String(heure).padStart(2, '0')}:${String(Math.floor(rnd() * 50)).padStart(2, '0')}:00`);
      const cfg = { activation: [5, 0], energieFaible: [10, 5], leger: [15, 5], classique: [25, 5], approfondi: [50, 10] }[mode];
      const cycles = mode === 'activation' ? 1 + (rnd() < 0.6 ? 1 : 0) : 1 + Math.floor(rnd() * (mode === 'approfondi' ? 2 : 3));
      const abandon = rnd() < 0.12;
      const minutes = Math.max(3, Math.round(cycles * cfg[0] * (abandon ? 0.4 : 1) + (rnd() * 4 - 2)));
      const cible = sequence[ordre[Math.min(idx, ordre.length - 1)]];
      if (!resteChapitre || resteChapitre.cible !== cible) resteChapitre = { cible, reste: cible.c.dureeMin };
      resteChapitre.reste -= minutes;
      const termine = resteChapitre.reste <= 0 && idx < ordre.length;
      const fin = new Date(debut.getTime() + (minutes + (cycles - 1) * cfg[1]) * 60000);
      const sid = nouvelId('ses_');
      let checkinId = null;
      if (rnd() < 0.55) {
        const energie = Math.max(1, Math.min(10, Math.round(3 + rnd() * 6)));
        const motivation = origine === 'blocage' ? 2 + Math.floor(rnd() * 2) : Math.max(1, Math.min(10, Math.round(3 + rnd() * 6)));
        checkinId = s.insert('checkins', { id: nouvelId('chk_'), date: new Date(debut.getTime() - 60000).toISOString(), energie, motivation, concentration: Math.max(1, Math.min(10, Math.round(3 + rnd() * 6))), temps: [15, 30, 30, 60][Math.floor(rnd() * 4)], passe: false, recommandation: mode }).id;
      } else if (rnd() < 0.5) {
        checkinId = s.insert('checkins', { id: nouvelId('chk_'), date: new Date(debut.getTime() - 60000).toISOString(), passe: true }).id;
      }
      if (origine === 'blocage') {
        s.insert('activations', { id: nouvelId('act_'), debut: new Date(debut.getTime() - (3 + Math.floor(rnd() * 6)) * 60000).toISOString(), fin: debut.toISOString(), index: 4, faites: [], issue: 'demarre', cause: rnd() < 0.5 ? ['fatigue', 'choixExcessif', 'difficulte', 'distraction'][Math.floor(rnd() * 4)] : null, activite: null, sessionId: sid });
      }
      let messageId = null;
      if (origine === 'flottant') {
        messageId = s.insert('messages', { id: nouvelId('msg_'), date: new Date(debut.getTime() - 60000).toISOString(), declencheur: rnd() < 0.5 ? 'sessionPrevue' : 'inactivite', cle: `demo:${sid}`, titre: 'Session prévue', texte: 'C’est l’heure prévue. Cinq minutes suffisent pour commencer.', reponse: 'commencer', reponduLe: debut.toISOString(), sessionId: sid }).id;
      }
      const motivationFaible = origine === 'blocage';
      const ses = {
        id: sid, debut: debut.toISOString(), fin: fin.toISOString(), mode, config: { travail: cfg[0], pause: cfg[1], premierCycle: cfg[0] }, origine, checkinId, activationId: null, messageId,
        formationId: cible.f.id, chapitreId: cible.c.id,
        activite: { formationId: cible.f.id, formation: cible.f.titre, chapitreId: cible.c.id, titre: cible.c.titre, type: cible.c.type, dureeMin: cible.c.dureeMin, services: cible.c.services },
        format: { video: 'video', lab: 'lab', quiz: 'quiz', examen: 'quiz', lecture: 'lecture' }[cible.c.type] || 'autre',
        objectif: `${cible.c.titre} — ${cible.f.titre}`, sens: null, etat: 'terminee', phase: null, cycle: cycles, cyclesTermines: abandon ? cycles - 1 : cycles,
        travailMs: minutes * 60000, minutesEffectives: minutes, nbPauses: rnd() < 0.3 ? 1 : 0, sansEvaluation: false, motivationFaible, resultat: termine ? 'chapitre_termine' : 'arret', pointArret: null, automatisation: null,
      };
      s.insert('sessions', ses);
      sessions.push(ses);
      pt(debut.toISOString(), motivationFaible ? 'demarrageMotivationFaible' : 'demarrage', ses.objectif, `demarrage:${sid}`);
      if (termine) {
        cible.c.statut = 'termine';
        cible.c.termineLe = fin.toISOString();
        if (cible.c.type === 'examen') cible.c.score = 68;
        const action = { video: 'video', lecture: 'video', lab: 'laboratoire', quiz: 'quiz', examen: 'examenBlanc' }[cible.c.type];
        pt(fin.toISOString(), action, `${cible.f.titre} — ${cible.c.titre}`, `chapitre:${cible.c.id}`);
        require('../domain/cartographie').surChapitreTermine(app, cible.c);
        idx++;
        resteChapitre = null;
      } else if (cible.c.statut === 'a_faire') cible.c.statut = 'en_cours';
    }
  }
  // Reprise après l'interruption : points de reprise
  const apres = sessions.find((x) => isoDate(x.debut) > addDays(aujourd, -14));
  if (apres) pt(apres.debut, 'reprise', 'Après 3 jours', `reprise:${isoDate(apres.debut)}`);

  // Chapitre en cours : Amazon EFS — Architecture, reprise à 7:40
  const efs = chapitresMaarek[8];
  efs.statut = 'en_cours';
  efs.positionSec = 460;
  maarek.reprise = { chapitreId: efs.id, positionSec: 460, note: 'Reprendre après la partie sur les cibles de montage.', date: addDays(aujourd, -1) + 'T20:10:00.000Z' };
  for (const c of chapitresMaarek) if (c.statut === 'en_cours' && c !== efs) { c.statut = 'termine'; c.termineLe = c.termineLe || addDays(aujourd, -2) + 'T20:00:00.000Z'; }

  // Session d'aujourd'hui (15 min) si l'heure le permet
  if (maintenant.getHours() >= 2) {
    const debut = new Date(maintenant.getTime() - 50 * 60000);
    const sid = nouvelId('ses_');
    s.insert('sessions', { id: sid, debut: debut.toISOString(), fin: new Date(debut.getTime() + 15 * 60000).toISOString(), mode: 'leger', config: { travail: 15, pause: 5, premierCycle: 15 }, origine: 'accueil', checkinId: null, formationId: maarek.id, chapitreId: efs.id, activite: { formationId: maarek.id, formation: maarek.titre, chapitreId: efs.id, titre: efs.titre, type: 'video', dureeMin: 18, services: ['efs'] }, format: 'video', objectif: `${efs.titre} — ${maarek.titre}`, etat: 'terminee', phase: null, cycle: 1, cyclesTermines: 1, travailMs: 15 * 60000, minutesEffectives: 15, nbPauses: 0, resultat: 'arret', pointArret: { positionSec: 460, position: '7:40', note: 'Reprendre après la partie sur les cibles de montage.' } });
    pt(debut.toISOString(), 'demarrage', efs.titre, `demarrage:${sid}`);
  }

  // Labs : un lab terminé il y a quatre jours, un lab commencé hier soir
  const labPasserelle = s.get('labs', ids['lab:Points de terminaison passerelle S3 et DynamoDB']);
  const lab3Tiers = s.get('labs', ids['lab:Architecture 3 tiers multi-AZ']);
  const sessionLab = (lab, debut, minutes, termine, note) => {
    const sid = nouvelId('ses_');
    const fin = new Date(debut.getTime() + minutes * 60000);
    s.insert('sessions', { id: sid, debut: debut.toISOString(), fin: fin.toISOString(), mode: 'approfondi', config: { travail: 50, pause: 10, premierCycle: 50 }, origine: 'planning', checkinId: null, formationId: null, chapitreId: null, labId: lab.id, activite: { labId: lab.id, formation: lab.plateforme, titre: lab.titre, type: 'lab', dureeMin: lab.dureeMin, services: lab.services, lien: lab.url, environnement: lab.environnement }, format: 'lab', objectif: `${lab.titre} — ${lab.plateforme}`, etat: 'terminee', phase: null, cycle: 1, cyclesTermines: 1, travailMs: minutes * 60000, minutesEffectives: minutes, nbPauses: 0, resultat: termine ? 'chapitre_termine' : 'arret', pointArret: note ? { positionSec: null, position: null, note } : null });
    pt(debut.toISOString(), 'demarrage', lab.titre, `demarrage:${sid}`);
    return fin;
  };
  if (labPasserelle) {
    const fin = sessionLab(labPasserelle, new Date(addDays(aujourd, -4) + 'T19:00:00.000Z'), 34, true);
    Object.assign(labPasserelle, { statut: 'termine', debuteLe: addDays(aujourd, -4) + 'T19:00:00.000Z', termineLe: fin.toISOString() });
    pt(fin.toISOString(), 'laboratoire', labPasserelle.titre, `lab:${labPasserelle.id}`);
    require('../domain/cartographie').surChapitreTermine(app, { services: labPasserelle.services, type: 'lab' });
  }
  if (lab3Tiers) {
    const note = 'VPC, sous-réseaux et ALB créés. Reste : groupe Auto Scaling et RDS Multi-AZ.';
    sessionLab(lab3Tiers, new Date(addDays(aujourd, -1) + 'T18:30:00.000Z'), 45, false, note);
    Object.assign(lab3Tiers, { statut: 'en_cours', debuteLe: addDays(aujourd, -1) + 'T18:30:00.000Z', reprise: { note, date: addDays(aujourd, -1) + 'T19:15:00.000Z' } });
  }

  // Démarches « Je n'arrive pas à commencer » arrêtées ou reportées (sans pénalité)
  s.insert('activations', { id: nouvelId('act_'), debut: addDays(aujourd, -9) + 'T21:10:00.000Z', fin: addDays(aujourd, -9) + 'T21:12:00.000Z', index: 1, faites: [{ etape: 'distractions' }], issue: 'arret', cause: 'fatigue', activite: null });
  s.insert('activations', { id: nouvelId('act_'), debut: addDays(aujourd, -20) + 'T19:30:00.000Z', fin: addDays(aujourd, -20) + 'T19:31:00.000Z', index: 0, faites: [], issue: 'report', cause: 'manqueTemps', activite: null });

  // Messages flottants ignorés ou reportés
  s.insert('messages', { id: nouvelId('msg_'), date: addDays(aujourd, -6) + 'T19:00:00.000Z', declencheur: 'sessionPrevue', cle: 'demo:ign1', titre: 'Session prévue — Laboratoire', texte: 'C’est l’heure prévue.', reponse: 'ignorer', reponduLe: addDays(aujourd, -6) + 'T19:00:30.000Z' });
  s.insert('messages', { id: nouvelId('msg_'), date: addDays(aujourd, -4) + 'T18:40:00.000Z', declencheur: 'inactivite', cle: 'demo:rep1', titre: 'Cinq minutes aujourd’hui ?', texte: 'Pas encore de session aujourd’hui.', reponse: 'reporter', reponduLe: addDays(aujourd, -4) + 'T18:41:00.000Z' });

  // Journal
  const j = (jours, type, texte, extra = {}) => s.insert('journal', { id: nouvelId('jou_'), date: addDays(aujourd, -jours) + 'T20:30:00.000Z', type, texte, ...extra });
  j(1, 'note', 'EFS : bien distinguer les modes de débit Elastic et Provisioned. Revoir le tableau des classes de stockage.', { transcription: 'note EFS bien distinguer les modes de débit Elastic et Provisioned revoir le tableau des classes de stockage' });
  j(5, 'chapitre', `Chapitre terminé : ${chapitresMaarek[7].titre}`);
  j(9, 'obstacle', 'Trop fatigué ce soir, la vidéo Organizations me paraissait longue.', { cause: 'fatigue' });
  j(17, 'note', 'Interruption de quelques jours (déplacement professionnel). Reprise prévue lundi.');
  j(22, 'obstacle', 'Je ne sais pas par quoi commencer entre Cantrill et Maarek.', { cause: 'choixExcessif' });

  // Révisions passées
  const cartes = s.all('cartes');
  cartes.forEach((c, i) => {
    if (i % 3 === 2 || i > 26) return;
    const n = 1 + Math.floor(rnd() * 4);
    let niveau = -1;
    const hist = [];
    for (let k = 0; k < n; k++) {
      const note = rnd() < 0.75 ? 2 : rnd() < 0.5 ? 1 : 0;
      niveau = note === 0 ? 0 : note === 1 ? Math.max(0, niveau) : niveau + 1;
      hist.push({ date: addDays(aujourd, -(n - k) * 4) + 'T20:45:00.000Z', note, juste: note >= 2 });
    }
    c.revision = { niveau, prochaine: addDays(aujourd, i % 4 === 0 ? 0 : 1 + (i % 6)), historique: hist };
    if (i % 5 === 0) c.verification = { statut: 'verifiee', date: addDays(aujourd, -10) + 'T10:00:00.000Z', url: (s.get('services', c.serviceId) || {}).docUrl || '' };
  });
  for (const k of [10, 18, 27]) pt(addDays(aujourd, -k) + 'T21:00:00.000Z', 'revision', 'Séance de révision', `revision:${addDays(aujourd, -k)}`);
  for (const [sid, dim, niv] of [['ebs', 'performances', 3], ['ebs', 'hauteDisponibilite', 2], ['iam', 'securite', 3], ['organizations', 'securite', 3], ['organizations', 'laboratoires', 3], ['s3', 'hauteDisponibilite', 2], ['kms', 'securite', 2], ['efs', 'principes', 2]]) {
    const svc = s.get('services', sid);
    if (svc && svc.dimensions[dim].niveau < niv) svc.dimensions[dim].niveau = niv;
  }
  p.premierLancement = false;
  return { ids };
}

/** Remplit le dépôt selon le mode : « exemple » (défaut), « demo » ou « vierge ». */
function peupler(app, mode = 'exemple') {
  if (mode === 'demo') return demo(app);
  if (mode === 'vierge') return vierge(app);
  return base(app);
}

module.exports = { peupler, base, demo, vierge, SERVICES, FORMATIONS, LABS };
