
package com.veridox.service;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
public class AiAnalysis {

    private final ChatClient chatClient;
    private final String analysisModel;
    private final String chatModel;

    public AiAnalysis(
            ChatClient.Builder chatClientBuilder,
            @Value("${GROQ_ANALYSIS_MODEL:openai/gpt-oss-20b}")
            String analysisModel,
            @Value("${GROQ_CHAT_MODEL:${OPENAI_CHAT_MODEL:openai/gpt-oss-20b}}")
            String chatModel) {

        this.chatClient = chatClientBuilder.build();
        this.analysisModel = analysisModel;
        this.chatModel = chatModel;
    }

    @Cacheable(
            value = "contractAnalysis",
            key = "T(java.util.Objects).hash(#contractText, #jurisdiction, #contractType)"
    )
    public String AnalysisContract(
            String contractText,
            String jurisdiction,
            String contractType) {

        if (contractText == null || contractText.isBlank()) {
            throw new IllegalArgumentException(
                    "Contract text cannot be empty."
            );
        }

        String safeJurisdiction =
                jurisdiction == null ? "GENERAL" : jurisdiction;

        String safeContractType =
                contractType == null ? "UNKNOWN" : contractType;

        String safeText = contractText.length() > 3000
                ? contractText.substring(0, 3000)
                : contractText;

        String prompt = """
                ROLE:
                You are a Senior Legal Document Analyst.
                Your priority is accuracy and responsible risk analysis.

                CONTEXT:
                The document is being reviewed under %s LAW.
                The user describes it as: %s.

                TASK 1: DOCUMENT CLASSIFICATION

                Determine whether the uploaded document is a legal contract,
                agreement, policy, or binding term sheet.

                SCENARIO A: NOT A CONTRACT

                Examples include certificates, diplomas, invoices,
                receipts, resumes and identity documents.

                - Do not perform a contract risk audit.
                - Set risk_score to 0.
                - Set risk_level to Safe.
                - Explain the document type in the summary.
                - Return empty arrays for key_risks,
                  missing_clauses and recommendations.

                SCENARIO B: IS A CONTRACT

                Perform a strict legal risk audit.
                Identify 3-5 distinct risks where supported by the text.

                TASK 2: OUTPUT FORMAT

                Return ONLY valid JSON.
                Do not include Markdown code fences or introductory text.

                JSON structure:

                {
                  "summary": "Executive summary",
                  "risk_score": 0,
                  "risk_level": "Low/Medium/High/Safe",
                  "key_risks": [
                    {
                      "clause": "Relevant short clause",
                      "severity": "High/Medium/Low",
                      "risk_explanation": "Explanation"
                    }
                  ],
                  "missing_clauses": [],
                  "recommendations": [],
                  "comparison_notes": "Industry comparison"
                }

                DOCUMENT TEXT:

                %s
                """.formatted(
                safeJurisdiction.toUpperCase(),
                safeContractType.toUpperCase(),
                safeText
        );

        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(analysisModel)
                .temperature(0.4)
                .build();

        return chatClient.prompt()
                .user(prompt)
                .options(options)
                .call()
                .content();
    }

    public String chatWithAI(
            String question,
            String contractText,
            String conversationId,
            String username) {

        String safeUsername =
                username == null || username.isBlank()
                        ? "User"
                        : username.trim();

        String systemPrompt;

        if (contractText != null && !contractText.isBlank()) {

            String safeText = contractText.length() > 15000
                    ? contractText.substring(0, 15000)
                    : contractText;

            systemPrompt = """
                    ROLE:
                    You are a strict Legal Contract Analyst.

                    USER CONTEXT:
                    Logged-in username: "%s"

                    INSTRUCTIONS:

                    1. Answer using only the supplied contract text.
                    2. Cite relevant clauses when possible.
                    3. If information is missing, say:
                       "I cannot find that information in this specific contract."
                    4. If asked for the user's username, use the
                       logged-in username above.
                    5. Do not invent personal details.
                    6. Keep answers concise and direct.

                    CONTRACT TEXT:

                    %s
                    """.formatted(safeUsername, safeText);

        } else {

            systemPrompt = """
                    ROLE:
                    You are an expert AI Legal Assistant.

                    USER CONTEXT:
                    Logged-in username: "%s"

                    INSTRUCTIONS:

                    1. Explain general legal concepts and definitions.
                    2. Provide information, not professional legal advice.
                    3. If asked for the username, use the logged-in
                       username above.
                    4. Do not invent personal details.
                    5. Be professional and educational.
                    6. Ask the user to upload a document if
                       document-specific analysis is required.
                    """.formatted(safeUsername);
        }

        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(chatModel)
                .temperature(0.5)
                .build();

        return chatClient.prompt()
                .system(systemPrompt)
                .user(question)
                .options(options)
                .call()
                .content();
    }
}
