package com.spareparts.inventory.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spareparts.inventory.entity.Product;
import com.spareparts.inventory.dto.OrderItemDto;
import com.spareparts.inventory.dto.OrderRequest;
import com.spareparts.inventory.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.spareparts.inventory.entity.User;
import com.spareparts.inventory.repository.UserRepository;

import com.spareparts.inventory.entity.ChatMessage;
import com.spareparts.inventory.repository.ChatMessageRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class AgentService {
    private static final Logger log = LoggerFactory.getLogger(AgentService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private AIService aiService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private OrderService orderService;

    @Autowired
    private PredictionService predictionService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FcmService fcmService;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    private record PendingOrder(OrderRequest request, long expires) {}
    private final java.util.Map<Long, PendingOrder> pending = new java.util.concurrent.ConcurrentHashMap<>();

    @Transactional
    public String processQuery(String userQuery, String provider, Long userId) {
        // Step 0: Get User Role and Language
        String role = "GUEST";
        String userName = "A user";
        User user = null;
        if (userId != null) {
            user = userRepository.findById(userId).orElse(null);
            if (user != null) {
                userName = user.getName() != null ? user.getName() : "User " + userId;
                if (user.getRole() != null) {
                    role = user.getRole().getName().name().replace("ROLE_", "");
                }
            }
        }
        String language = detectLanguage(userQuery);

        // Step 0.2: Save User Query to History
        if (user != null) {
            saveChatMessage(user, userQuery, false);
        }

        // A reply to "Confirm order?" (any other message drops the pending order)
        PendingOrder waiting = userId == null ? null : pending.remove(userId);
        if (waiting != null && System.currentTimeMillis() < waiting.expires()) {
            String answer = userQuery.trim().toLowerCase().replaceAll("[.!]+$", "");
            String result = null;
            if (answer.matches("yes|y|confirm|ok|हाँ|हां|हो|होय")) {
                var order = orderService.createOrder(waiting.request(), userId);
                result = "Order #" + order.getId() + " placed. Total: ₹" + order.getTotalAmount();
            } else if (answer.matches("no|n|cancel|नहीं|नको")) {
                result = "Order cancelled.";
            }
            if (result != null) {
                if (user != null) saveChatMessage(user, result, true);
                return result;
            }
        }

        // Step 0.5: Handle "Need Assistance"
        String queryLower = userQuery.toLowerCase();
        if (queryLower.contains("need assistance") || queryLower.contains("help support") || 
            queryLower.contains("मदद चाहिए") || queryLower.contains("सहायता") || 
            queryLower.contains("मदत हवी")) {
            
            String adminMsg = String.format("%s needs assistance with the AI chatbot. Query: \"%s\"", userName, userQuery);
            fcmService.sendToAdminAndSuperManager("User Needs Assistance", adminMsg, null);
            
            String response;
            if (language.equals("Hindi")) {
                response = "मैंने एडमिन को सूचित कर दिया है। वे जल्द ही आपसे संपर्क करेंगे। आपकी क्या सहायता कर सकता हूँ?";
            } else if (language.equals("Marathi")) {
                response = "मी ॲडमिनला सूचित केले आहे. ते लवकरच तुमच्याशी संपर्क साधतील. मी तुम्हाला कशी मदत करू शकतो?";
            } else {
                response = "I have notified the admin. They will get back to you shortly. How else can I assist you?";
            }
            if (user != null) saveChatMessage(user, response, true);
            return response;
        }

        // Step 1: Detect action using AI
        // Step 0.6: Quick stock check without AI
        if (queryLower.contains("check stock") || queryLower.contains("stock of") ||
                queryLower.contains("availability") || queryLower.contains("available") ||
                queryLower.contains("स्टॉक") || queryLower.contains("उपलब्ध")) {
            List<String> tokens = List.of(userQuery.split("\\W+"));
            List<Product> matches = tokens.stream()
                    .filter(t -> t.length() > 2 &&
                            !t.equalsIgnoreCase("check") &&
                            !t.equalsIgnoreCase("stock") &&
                            !t.equalsIgnoreCase("availability") &&
                            !t.equalsIgnoreCase("available"))
                    .flatMap(t -> productRepository.findByNameContainingIgnoreCaseOrPartNumberContainingIgnoreCase(t, t).stream())
                    .distinct()
                    .limit(10)
                    .toList();
            if (!matches.isEmpty()) {
                String results = matches.stream()
                        .limit(5)
                        .map(p -> "• " + p.getName() + " (" + p.getPartNumber() + ") - ₹" + p.getSellingPrice() + " (Stock: " + p.getStock() + ")")
                        .collect(Collectors.joining("\n"));
                
                String rawResponse = String.format(
                        "📦 Here's what I found in stock:\n\n%s\n\n" +
                        "💡 You can:\n" +
                        "• Create an invoice for any item\n" +
                        "• Ask for bulk pricing\n" +
                        "• Check alternative parts\n\n" +
                        "👉 Need help choosing the right part?",
                        results
                );
                String enhancedResponse = enhanceResponse(rawResponse, language, role, provider, userId);
                if (user != null) saveChatMessage(user, enhancedResponse, true);
                return enhancedResponse;
            } else {
                String rawResponse = "Please specify the part name or part number to check stock.";
                if (language.equals("Hindi")) {
                    rawResponse = "कृपया उस पुर्जे का नाम या पार्ट नंबर बताएं जिसका स्टॉक आप चेक करना चाहते हैं।";
                } else if (language.equals("Marathi")) {
                    rawResponse = "कृपया ज्या भागाचा स्टॉक तपासायचा आहे त्या भागाचे नाव किंवा पार्ट नंबर सांगा.";
                }
                String enhancedResponse = enhanceResponse(rawResponse, language, role, provider, userId);
                if (user != null) saveChatMessage(user, enhancedResponse, true);
                return enhancedResponse;
            }
        }

        String actionPrompt = String.format(
                "You are a specialized action-detector for a spare parts shop assistant.\n" +
                "Role: %s\n" +
                "Language: %s\n" +
                "Convert the user's query into a JSON object.\n" +
                "Actions available:\n" +
                "1. search_product: If the user is looking for a part or checking availability.\n" +
                "2. create_invoice: If the user wants to buy, order, create a bill, or invoice for items.\n" +
                "3. stock_prediction: If the user asks about what to restock, low stock items, or future demand.\n" +
                "4. get_recommendations: If the user asks for best-selling parts, top items, or suggestions.\n" +
                "5. general_query: For anything else (greetings, general help, maintenance advice).\n\n" +
                "Return ONLY a JSON object in this format:\n" +
                "{\n" +
                "  \"action\": \"search_product\" | \"create_invoice\" | \"stock_prediction\" | \"get_recommendations\" | \"general_query\",\n" +
                "  \"product\": \"name of the product if mentioned, else null\",\n" +
                "  \"quantity\": number if mentioned, else 1\n" +
                "}\n\n" +
                "User Query: %s", role, language, userQuery);

        String aiResponse = aiService.askAI(actionPrompt, provider, null);

        try {
            String jsonStr = extractJson(aiResponse);
            if (jsonStr.trim().startsWith("{") && jsonStr.trim().endsWith("}")) {
                JsonNode node = objectMapper.readTree(jsonStr);
                String action = node.has("action") ? node.get("action").asText() : "general_query";
                String product = node.has("product") && !node.get("product").isNull() ? node.get("product").asText() : null;
                int quantity = node.has("quantity") ? node.get("quantity").asInt() : 1;

                log.info("AgentService: Role: {}, Lang: {}, Action: {}, Product: {}, Qty: {}", role, language, action, product, quantity);

                if (role.equalsIgnoreCase("MECHANIC") && action.equals("delete_product")) {
                    return language.equals("Hindi") ? "❌ आपके पास यह कार्य करने की अनुमति नहीं है।" : "❌ You do not have permission to perform this action.";
                }

                switch (action) {
                    case "search_product":
                        if (product != null) {
                            List<Product> matches = productRepository.findByNameContainingIgnoreCaseOrPartNumberContainingIgnoreCase(product, product);
                            if (!matches.isEmpty()) {
                                String results = matches.stream()
                                        .limit(5)
                                        .map(p -> "• " + p.getName() + " (" + p.getPartNumber() + ") - ₹" + p.getSellingPrice() + " (Stock: " + p.getStock() + ")")
                                        .collect(Collectors.joining("\n"));
                                
                                String rawResponse = String.format(
                                        "🔍 I found %d matching parts for you:\n\n%s\n\n" +
                                        "💡 Suggestions:\n" +
                                        "• You can ask me to create an invoice\n" +
                                        "• Check availability for a specific part\n" +
                                        "• Ask for similar or cheaper alternatives\n\n" +
                                        "👉 What would you like to do next?",
                                        matches.size(), results
                                );
                                String enhancedResponse = enhanceResponse(rawResponse, language, role, provider, userId);
                                if (user != null) saveChatMessage(user, enhancedResponse, true);
                                return enhancedResponse;
                            }
                        }
                        break;

                    case "create_invoice":
                        if (product != null) {
                            List<Product> matches = productRepository.findByNameContainingIgnoreCaseOrPartNumberContainingIgnoreCase(product, product);
                            if (!matches.isEmpty()) {
                                Product p = matches.get(0);
                                boolean roleAllowed = role.equalsIgnoreCase("RETAILER") || role.equalsIgnoreCase("MECHANIC")
                                        || role.equalsIgnoreCase("ADMIN") || role.equalsIgnoreCase("SUPER_MANAGER");
                                if (roleAllowed && p.getWholesaler() != null && userId != null) {
                                    OrderItemDto item = new OrderItemDto();
                                    item.setProductId(p.getId());
                                    item.setProductName(p.getName());
                                    item.setQuantity(Math.max(1, quantity));
                                    OrderRequest req = new OrderRequest();
                                    req.setSellerId(p.getWholesaler().getId());
                                    req.setItems(java.util.List.of(item));
                                    pending.put(userId, new PendingOrder(req, System.currentTimeMillis() + 300_000));
                                    String question = "Confirm order: " + Math.max(1, quantity) + " x " + p.getName()
                                            + " (" + p.getPartNumber() + ")?\nReply YES to place it or NO to cancel.";
                                    if (user != null) saveChatMessage(user, question, true);
                                    return question;
                                }
                                String rawResponse = String.format("I can help you create an invoice for %d x %s.\nI've identified the part as: %s (₹%.2f).\nPlease add this item to your cart to proceed.", 
                                        quantity, p.getName(), p.getName(), p.getSellingPrice());
                                String enhancedResponse = enhanceResponse(rawResponse, language, role, provider, userId);
                                if (user != null) saveChatMessage(user, enhancedResponse, true);
                                return enhancedResponse;
                            }
                            return enhanceResponse("I couldn't find the exact product '" + product + "' to create an invoice.", language, role, provider, userId);
                        }
                        return enhanceResponse("What product would you like to create an invoice for?", language, role, provider, userId);

                    case "stock_prediction":
                        if (!role.equalsIgnoreCase("ADMIN") && !role.equalsIgnoreCase("SUPER_MANAGER")) {
                            return language.equals("Hindi") ? "❌ आपके पास स्टॉक भविष्यवाणी देखने की अनुमति नहीं है।" : "❌ You do not have permission to view stock predictions.";
                        }
                        List<String> stockAdvice = predictionService.getRestockSuggestions();
                        if (stockAdvice.isEmpty()) {
                            return enhanceResponse("✅ All stock levels look good for now.", language, role, provider, userId);
                        }
                        String adviceStr = String.join("\n", stockAdvice);
                        return enhanceResponse("Here are the restock suggestions:\n" + adviceStr, language, role, provider, userId);

                    case "get_recommendations":
                        List<Object[]> topSelling = productRepository.getTopSellingProducts();
                        if (topSelling.isEmpty()) {
                            return enhanceResponse("I don't have enough sales data to make recommendations yet.", language, role, provider, userId);
                        }
                        String recommendations = topSelling.stream()
                                .limit(5)
                                .map(o -> "• " + o[0] + " (Sold: " + o[1] + ")")
                                .collect(Collectors.joining("\n"));
                        return enhanceResponse("🔥 Here are our top-selling parts right now:\n\n" + recommendations, language, role, provider, userId);

                    default:
                        break;
                }
            }
        } catch (Exception e) {
            log.error("AgentService: Error parsing AI action JSON: {}. AI Response was: {}", e.getMessage(), aiResponse);
        }

        // Default: Let the standard conversational AIService handle it
        String historyText = getChatHistoryText(userId);
        String conversationalPrompt = String.format(
                "You are an intelligent spare parts assistant named Parts Mitra AI.\n" +
                "User Role: %s\n" +
                "Language: %s\n\n" +
                "Conversation History:\n%s\n\n" +
                "User Query: %s\n\n" +
                "Instructions:\n" +
                "- Respond in a natural, human-like way\n" +
                "- Be helpful, polite, and slightly conversational\n" +
                "- Provide useful suggestions or next steps\n" +
                "- If product related, guide user to next action\n" +
                "- Keep response clear and structured\n" +
                "- Avoid robotic tone\n" +
                "- Use bullet points if needed\n" +
                "- Respond ONLY in %s\n\n" +
                "Response:",
                role, language, historyText, userQuery, language
        );
        String finalResponse = aiService.askAI(conversationalPrompt, provider, userId);
        if (user != null) saveChatMessage(user, finalResponse, true);
        return finalResponse;
    }

    private void saveChatMessage(User user, String content, boolean isBot) {
        try {
            ChatMessage msg = new ChatMessage();
            msg.setUser(user);
            msg.setContent(content);
            msg.setBot(isBot);
            chatMessageRepository.save(msg);
        } catch (Exception e) {
            log.error("Error saving chat message: {}", e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public String getChatHistoryText(Long userId) {
        if (userId == null) return "No history.";
        try {
            User user = userRepository.findById(userId).orElse(null);
            if (user == null) return "No history.";
            
            Pageable lastFive = PageRequest.of(0, 5, Sort.by("createdAt").descending());
            List<ChatMessage> history = chatMessageRepository.findByUserOrderByCreatedAtDesc(user, lastFive);
            
            // Reverse to get chronological order
            List<ChatMessage> chronological = new ArrayList<>(history);
            Collections.reverse(chronological);
            
            return chronological.stream()
                    .map(m -> (m.isBot() ? "AI: " : "User: ") + m.getContent())
                    .collect(Collectors.joining("\n"));
        } catch (Exception e) {
            log.error("Error fetching chat history: {}", e.getMessage());
            return "Error loading history.";
        }
    }

    private String enhanceResponse(String rawResponse, String language, String role, String provider, Long userId) {
        try {
            String prompt = String.format(
                    "Improve the following response to be more helpful, natural, and smart for a spare parts app.\n\n" +
                    "Role: %s\n" +
                    "Language: %s\n\n" +
                    "Rules:\n" +
                    "- Keep meaning same\n" +
                    "- Make it more human-like and conversational\n" +
                    "- Use emojis where appropriate\n" +
                    "- Add helpful suggestions if missing\n" +
                    "- Improve formatting with bullet points if needed\n" +
                    "- Respond ONLY in %s\n\n" +
                    "Response to enhance:\n%s",
                    role, language, language, rawResponse
            );
            return aiService.askAI(prompt, provider, userId);
        } catch (Exception e) {
            log.error("Error enhancing response: {}", e.getMessage());
            return rawResponse;
        }
    }

    private String detectLanguage(String text) {
        if (text == null) return "English";
        if (text.matches(".*[\\u0900-\\u097F].*")) {
            // Hindi and Marathi use Devanagari. Simple check for common Marathi words.
            if (text.contains("का") || text.contains("आहे") || text.contains("नाही") || text.contains("करा")) {
                return "Marathi";
            }
            return "Hindi";
        }
        return "English";
    }

    private String extractJson(String aiResponse) {
        String jsonStr = aiResponse;
        if (jsonStr.contains("```json")) {
            jsonStr = jsonStr.substring(jsonStr.indexOf("```json") + 7, jsonStr.lastIndexOf("```")).trim();
        } else if (jsonStr.contains("```")) {
            jsonStr = jsonStr.substring(jsonStr.indexOf("```") + 3, jsonStr.lastIndexOf("```")).trim();
        }
        return jsonStr;
    }
}
