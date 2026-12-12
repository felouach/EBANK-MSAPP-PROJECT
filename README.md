# EBank Microservices

Le projet réunit une interface Angular, une passerelle Spring Cloud, un serveur Eureka et les services clients, comptes et chatbot.

## Démarrage avec Docker Compose

1. Renseigner GROQ_API_KEY dans le fichier local .env pour activer le chatbot.
2. Exécuter `docker compose up --build` depuis la racine.
3. Ouvrir http://localhost:8080 pour consulter les comptes ou utiliser le chatbot.

La passerelle écoute sur http://localhost:9999 et Eureka sur http://localhost:8761. Les bases en mémoire sont destinées aux démonstrations locales.

## Parcours de crédit

Le parcours utilise Keycloak, Kafka, deux bases H2 persistantes et un bot Telegram via MCP. Consultez le [guide de démonstration et le schéma](docs/credit-demonstration.md) pour les comptes fictifs, la configuration, les captures attendues et les scénarios de vérification.
