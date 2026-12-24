package com.spareparts.inventory.service;

import com.spareparts.inventory.entity.*;
import com.spareparts.inventory.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;
import java.util.stream.Collectors;

/** Built-in assistant. Runs entirely on this server using your own database. */
@Service
public class AIService {
    @Autowired private ProductRepository productRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ChatMessageRepository chatMessageRepository;
    @Autowired private AITrainingCorrectionRepository trainingCorrectionRepository;
    @Autowired private FcmService fcmService;

    @Transactional
    public String askAI(String prompt, String provider, Long userId) {
        String text = prompt == null ? "" : prompt.trim();
        if (text.isEmpty()) return "Type a part name or part number.";
        User user = userId == null ? null : userRepository.findById(userId).orElse(null);
        String reply = trainingCorrectionRepository.findTopByPromptIgnoreCaseOrderByCreatedAtDesc(text)
                .map(AITrainingCorrection::getCorrectedResponse)
                .orElseGet(() -> answer(text, user));
        if (user != null) {
            save(user, text, false);
            save(user, reply, true);
        }
        return reply;
    }

    private String answer(String text, User user) {
        boolean hindi = text.codePoints().anyMatch(c -> c >= 0x0900 && c <= 0x097F);
        switch (LocalMatcher.intent(text)) {
            case ASSIST:
                String who = user != null && user.getName() != null ? user.getName() : "A user";
                fcmService.sendToAdminAndSuperManager("User Needs Assistance", who + " asked: " + text, null);
                return hindi ? "एडमिन को सूचना भेज दी है।" : "I have notified the admin.";
            case GREETING:
            case HELP:
                return hindi ? "पार्ट का नाम या नंबर बताइए। मैं कीमत और स्टॉक बताऊँगा।"
                        : "Ask me for a part by name or number to see price and stock. You can also ask for top selling parts.";
            case TOP:
                String top = productRepository.getTopSellingProducts().stream().limit(5)
                        .map(o -> "• " + o[1] + " (sold " + o[2] + ")").collect(Collectors.joining("\n"));
                return top.isEmpty() ? "There is not enough sales data yet." : "Top selling parts:\n" + top;
            default:
                List<Product> found = find(text, 5);
                if (found.isEmpty()) {
                    return hindi ? "यह पार्ट नहीं मिला। पार्ट नंबर लिखकर देखें।"
                            : "I could not find that part. Try the part number or a shorter name, such as \"brake pad\".";
                }
                String lines = found.stream().map(p -> line(p, user)).collect(Collectors.joining("\n"));
                String next = LocalMatcher.intent(text) == LocalMatcher.Intent.ORDER
                        ? "\nTo order, add the part to your cart and check out." : "";
                return (hindi ? "मिले हुए पार्ट:\n" : "Here is what I found:\n") + lines + next;
        }
    }

    private String line(Product p, User user) {
        String role = user != null && user.getRole() != null ? user.getRole().getName().name() : "";
        Object price = role.endsWith("MECHANIC") ? p.getMechanicPrice()
                : role.endsWith("RETAILER") ? p.getRetailerPrice()
                : role.endsWith("WHOLESALER") ? p.getWholesalerPrice() : p.getSellingPrice();
        if (price == null || "0".equals(price.toString()) || "0.00".equals(price.toString())) price = p.getSellingPrice();
        String stock = p.getStock() != null && p.getStock() > 0 ? p.getStock() + " in stock" : "out of stock";
        return "• " + p.getName() + " (" + p.getPartNumber() + "): ₹" + price + ", " + stock;
    }

    private List<Product> find(String text, int limit) {
        List<String> query = LocalMatcher.words(text);
        if (query.isEmpty()) return List.of();
        List<Map.Entry<Integer, Product>> scored = new ArrayList<>();
        for (Product p : productRepository.findByDeletedFalse()) {
            if (!p.isEnabled()) continue;
            int s = LocalMatcher.score(query, p.getName(), p.getPartNumber());
            if (s > 0) scored.add(new AbstractMap.SimpleEntry<>(s, p));
        }
        scored.sort((a, b) -> Integer.compare(b.getKey(), a.getKey()));
        return scored.stream().limit(limit).map(Map.Entry::getValue).collect(Collectors.toList());
    }

    private void save(User user, String content, boolean bot) {
        ChatMessage m = new ChatMessage();
        m.setUser(user);
        m.setContent(content);
        m.setBot(bot);
        chatMessageRepository.save(m);
    }

    @Transactional(readOnly = true)
    public List<String> suggestNames(String query) {
        return find(query, 3).stream().map(Product::getName).collect(Collectors.toList());
    }

    public String generateProductDescription(String name, String partNumber, String category) {
        return name + (category == null || category.isBlank() ? "" : " for the " + category + " category")
                + (partNumber == null || partNumber.isBlank() ? "" : ". Part number " + partNumber) + ".";
    }

    public String parseBillImage(MultipartFile file) {
        return "{\"error\": \"Automatic bill reading is off. Enter the bill details manually.\"}";
    }

    public String searchByPhoto(MultipartFile image, String provider) {
        return "Photo search is not available. Type or speak the part name, or scan its barcode.";
    }

    public String searchByVoice(MultipartFile audio, String provider) {
        return "Tap the mic and speak your question.";
    }
}
