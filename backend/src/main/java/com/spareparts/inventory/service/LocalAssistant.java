package com.spareparts.inventory.service;

import com.spareparts.inventory.entity.*;
import com.spareparts.inventory.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/** Answers simple questions in-app. Returns empty when the full AI flow is needed. */
@Service
public class LocalAssistant {
    @Autowired private ProductRepository productRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ChatMessageRepository chatMessageRepository;
    @Autowired private AITrainingCorrectionRepository corrections;

    @Transactional
    public Optional<String> tryAnswer(String prompt, Long userId) {
        String text = prompt == null ? "" : prompt.trim();
        if (text.isEmpty()) return Optional.of("Type a part name or part number.");
        if (text.toLowerCase().matches("(yes|y|no|n|ok|confirm|cancel)[.!]*")) return Optional.empty();
        User user = userId == null ? null : userRepository.findById(userId).orElse(null);
        Optional<String> reply = corrections.findTopByPromptIgnoreCaseOrderByCreatedAtDesc(text)
                .map(AITrainingCorrection::getCorrectedResponse)
                .or(() -> answer(text, user));
        if (user != null && reply.isPresent()) {
            save(user, text, false);
            save(user, reply.get(), true);
        }
        return reply;
    }

    private Optional<String> answer(String text, User user) {
        switch (LocalMatcher.intent(text)) {
            case GREETING:
                return Optional.of("Hello! Ask me for a part by name or number.");
            case TOP:
                String top = productRepository.getTopSellingProducts().stream().limit(5)
                        .map(o -> "• " + o[1] + " (sold " + o[2] + ")").collect(Collectors.joining("\n"));
                return top.isEmpty() ? Optional.empty() : Optional.of("Top selling parts:\n" + top);
            case SEARCH:
                return search(text, user);
            default: // orders, admin help and general questions use the full flow
                return Optional.empty();
        }
    }

    private Optional<String> search(String text, User user) {
        // Only plain lookups in English script; Hindi/Marathi replies come from the full flow
        if (text.codePoints().anyMatch(c -> c >= 0x0900 && c <= 0x097F)) return Optional.empty();
        List<String> query = LocalMatcher.words(text);
        if (query.isEmpty() || query.size() > 4) return Optional.empty();
        List<Product> found = productRepository.findByDeletedFalse().stream()
                .filter(Product::isEnabled)
                // every word must match, so "will this fit my bike" goes to the full AI
                .filter(p -> query.stream().allMatch(w -> LocalMatcher.score(List.of(w), p.getName(), p.getPartNumber()) > 0))
                .limit(5).collect(Collectors.toList());
        if (found.isEmpty()) return Optional.empty();
        return Optional.of("Here is what I found:\n"
                + found.stream().map(p -> line(p, user)).collect(Collectors.joining("\n")));
    }

    private String line(Product p, User user) {
        String role = user != null && user.getRole() != null ? user.getRole().getName().name() : "";
        Object price = role.endsWith("MECHANIC") ? p.getMechanicPrice()
                : role.endsWith("RETAILER") ? p.getRetailerPrice()
                : role.endsWith("WHOLESALER") ? p.getWholesalerPrice() : p.getSellingPrice();
        if (price == null || price.toString().matches("0(\\.0+)?")) price = p.getSellingPrice();
        String stock = p.getStock() != null && p.getStock() > 0 ? p.getStock() + " in stock" : "out of stock";
        return "• " + p.getName() + " (" + p.getPartNumber() + "): ₹" + price + ", " + stock;
    }

    private void save(User user, String content, boolean bot) {
        ChatMessage m = new ChatMessage();
        m.setUser(user);
        m.setContent(content);
        m.setBot(bot);
        chatMessageRepository.save(m);
    }
}
