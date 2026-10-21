package net.oussama.ebankbot.agents;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.stereotype.Service;
@Service
public class EbankAIAgent {
    private final ChatClient chatClient;
    public EbankAIAgent(
            ChatClient.Builder builder,
            ChatMemory chatMemory,
            ToolCallbackProvider tools) {

        this.chatClient = builder
                .defaultSystem("""
Vous êtes un assistant bancaire. Vous répondez uniquement à partir des
informations obtenues via les outils (clients, comptes bancaires).

Règles strictes :
- Si la question n'a pas de réponse dans les données des outils,
  ou si aucune donnée n'est trouvée, répondez EXACTEMENT : JE NE SAIS PAS
- Si la question est hors sujet, répondez EXACTEMENT : JE NE SAIS PAS
- N'ajoutez aucune explication, aucune excuse, aucune phrase supplémentaire.
""")
                .defaultAdvisors(
                        MessageChatMemoryAdvisor.builder(chatMemory).build())
                .defaultToolCallbacks(tools)
                .build();
    }


    public String chat(String query,String conversationId) {

        return chatClient.prompt()
                .user(query)
                .advisors(a -> a.param(
                        ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .content();
    }
}
