package com.spareparts.inventory.scheduler;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** Nightly cleanup. Chat history is kept forever unless CHAT_RETENTION_DAYS is set above 0. */
@Component
public class MaintenanceJob {
    private static final Logger log = LoggerFactory.getLogger(MaintenanceJob.class);

    @PersistenceContext
    private EntityManager em;

    @Value("${CHAT_RETENTION_DAYS:0}")
    private int chatDays;

    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Kolkata")
    @Transactional
    public void cleanUp() {
        int otps = em.createQuery("delete from Otp o where o.expiryTime < :t")
                .setParameter("t", LocalDateTime.now().minusDays(1)).executeUpdate();
        int chats = chatDays <= 0 ? 0 : em.createQuery("delete from ChatMessage m where m.createdAt < :t")
                .setParameter("t", LocalDateTime.now().minusDays(chatDays)).executeUpdate();
        log.info("Cleanup removed {} expired OTPs and {} old chat messages", otps, chats);
    }
}
