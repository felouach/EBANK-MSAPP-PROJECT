# Démonstration du parcours de crédit

## Architecture

```mermaid
flowchart LR
  C[Client] --> A[Angular]
  Q[Conseiller] --> A
  A <-->|OIDC avec PKCE| K[Keycloak]
  A -->|JWT OAuth 2.0| G[API Gateway]
  G --> R[Service crédit]
  G --> N[Service notifications]
  C --> T[Telegram en privé]
  T --> B[Bot crédit]
  B -->|MCP interne : association, dépôt confirmé, suivi| R
  K -.->|Clés publiques et validation JWT| R
  K -.->|Clés publiques et validation JWT| N
  R --> D[(Crédits, associations et outbox)]
  D -->|Publication après commit, clé = référence| F[Kafka : credit-events]
  F -->|Événements DECIDED| N
  N --> H[(Notifications uniques par eventId)]
```

## Lancement local

Utilisez Docker Desktop et Docker Compose. Le port 8080 doit être libre. Ouvrez [l’espace crédit](http://localhost:8080/credit) avec le nom d’hôte `localhost`, celui déclaré dans Keycloak.

- Lancez l’application avec `docker compose up -d --build`.
- Pour activer Telegram, créez un bot de démonstration et renseignez `TELEGRAM_BOT_TOKEN` et `TELEGRAM_MCP_SECRET` dans le `.env` local. Le secret MCP doit être aléatoire et contenir au moins 32 caractères. Exemple de génération avec PowerShell 7 :

  ```powershell
  [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
  ```

- Lancez alors `docker compose --profile telegram up -d --build`. Le bot utilise uniquement les conversations privées et reçoit l’identifiant Telegram via l’API du bot. Son secret MCP reste interne à Compose.
- Le chatbot web existant utilise sa propre configuration `GROQ_API_KEY`. Le parcours Telegram de crédit suit un dialogue déterministe et ne dépend pas de Groq.
- Les services de crédit et de notifications ont chacun leur propre volume H2. Kafka fonctionne en mode KRaft sur le réseau Compose, avec le broker `kafka:9092`, le topic `credit-events` et le groupe consommateur `credit-notifications`. La création du topic est activée automatiquement par la configuration locale.
- Les comptes Keycloak et le client de test `ebank-demo-tests` sont destinés uniquement à l’environnement de démonstration. Le client Angular utilise le code d’autorisation et PKCE. Désactivez les comptes de démonstration et le client de test avant un déploiement réel.
- Pour démarrer le dépôt Git publié avec une copie locale modifiée du chatbot Discord, utilisez une copie de travail où les modifications Discord sont absentes, ou conservez l’image du chatbot publiée avec `--no-build`.

## Comptes fictifs

| Identifiant | Rôle | Mot de passe de démonstration |
|---|---|---|
| client1 | Client | Ebank-demo-2026! |
| client2 | Client | Ebank-demo-2026! |
| conseiller | Conseiller | Ebank-demo-2026! |

## Scénario à présenter

1. Connectez-vous comme `client1`. Déposez une demande de 12 000 sur 24 mois. Vérifiez la référence et le statut **En attente**.
2. Sur la même session Angular, générez le code d’association. Envoyez `/lier CODE` en privé au bot Telegram avant son expiration.
3. Sur Telegram, envoyez `/credit`, saisissez `8000` et `18`. Vérifiez dans Angular que le brouillon n’apparaît pas. Envoyez `/annuler` et vérifiez à nouveau. Recommencez puis envoyez `/confirmer`. Notez la nouvelle référence et vérifiez qu’Angular montre les deux canaux.
4. Connectez-vous comme `conseiller`. Filtrez sur la date de dépôt, vérifiez les deux demandes et les compteurs. Arrêtez le consommateur avec `docker compose stop notification-service`.
5. Traitez la demande Telegram en entrant un motif. Vérifiez la décision, la baisse du compteur **En attente** et l’apparition du délai moyen. Une deuxième décision sur la même référence doit échouer avec HTTP 409.
6. Redémarrez le consommateur avec `docker compose start notification-service`. Reconnectez-vous comme `client1` et actualisez pour voir le statut et une seule notification.
7. Pour rejouer l’événement, récupérez les couples clé et valeur avec la commande suivante. Choisissez la ligne contenant la référence et `"type":"DECIDED"`.

   ```powershell
   docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic credit-events --from-beginning --timeout-ms 5000 --property print.key=true --property key.separator='|'
   ```

   Copiez la ligne complète dans la variable PowerShell `$eventLine` puis publiez-la de nouveau en conservant sa clé et son identifiant.

   ```powershell
   $eventLine | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 --topic credit-events --property parse.key=true --property key.separator='|'
   ```

   Actualisez Angular et vérifiez qu’il n’y a toujours qu’une notification pour cette décision.
8. Dans la session de `client2`, vérifiez que les demandes de `client1` sont absentes. Avec son jeton, `GET /CREDIT/credits/{reference}` doit répondre 404. Avec un jeton client, `GET /CREDIT/advisor/dashboard` et `POST /CREDIT/advisor/credits/{reference}/decision` doivent répondre 403.
9. Présentez l’extension avec `/suivi` depuis le compte Telegram associé. Le bot doit lister les deux références et leurs statuts.

## Captures de démonstration

![Espace client avec les deux canaux et ses notifications](screenshots/client.jpg)

![Tableau de bord conseiller avec les deux canaux](screenshots/conseiller.jpg)

**Suivi Telegram.** La commande `/suivi` affiche les demandes du client associé et leur statut. La première référence de la capture correspond à la demande utilisée pour le rejeu Kafka.

![Réponse du bot Telegram avec les références et statuts fictifs](screenshots/telegram-suivi.jpg)

**Rejeu Kafka.** Le même événement de décision a été republié avec sa clé et son identifiant d’origine. Après rattrapage du consommateur, l’API client renvoie toujours exactement une notification pour cette demande. Le relevé ci-dessous reprend les résultats du test local.

![Résultat du test Kafka, une notification avant et après le rejeu](screenshots/kafka-rejeu.png)

## Vérifications reproductibles

Avec les services démarrés et PowerShell 7, exécutez `pwsh -File scripts/verify-credit.ps1` pour tester le dépôt HTTP, les droits, la décision, les compteurs et la réception d’une notification.

Sur des données de démonstration jetables, `docker compose --profile telegram run --rm --build --no-deps telegram-credit python verify_mcp.py` vérifie le dialogue du bot et les appels MCP réels avec un identifiant Telegram fictif. Ce test modifie l’association de `client1` et crée une demande. Le scénario peut aussi être vérifié dans Telegram avec un jeton de bot configuré dans le fichier local `.env`.
