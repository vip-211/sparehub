package com.spareparts.inventory.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

@Configuration
public class DatabaseConfig {

    @Bean
    @Primary
    public DataSource dataSource(Environment env) {
        // Environment (not System.getenv) so values from .env work too
        String raw = first(env.getProperty("SPRING_DATASOURCE_URL"), env.getProperty("DATABASE_URL"));
        if (raw == null) {
            throw new IllegalStateException("DATABASE_URL is not set. Add it to your host's environment "
                    + "variables, e.g. postgresql://user:password@host:5432/dbname");
        }
        String url = raw.trim().replaceAll("^[\"']+|[\"']+$", "")
                .replaceFirst("^(jdbc:)?postgres(ql)?://", "");

        HikariDataSource ds = new HikariDataSource();
        ds.setDriverClassName("org.postgresql.Driver");

        // Split at the LAST '@' so passwords containing '@' or ':' survive
        int at = url.lastIndexOf('@');
        if (at >= 0) {
            String[] user = url.substring(0, at).split(":", 2);
            ds.setUsername(decode(user[0]));
            ds.setPassword(user.length > 1 ? decode(user[1]) : "");
            url = url.substring(at + 1);
        } else {
            ds.setUsername(env.getProperty("SPRING_DATASOURCE_USERNAME"));
            ds.setPassword(env.getProperty("SPRING_DATASOURCE_PASSWORD"));
        }
        ds.setJdbcUrl("jdbc:postgresql://" + url); // keeps ?sslmode=... parameters
        ds.setMaximumPoolSize(env.getProperty("DB_POOL_MAX", Integer.class, 5));
        ds.setMinimumIdle(env.getProperty("DB_POOL_MIN", Integer.class, 1));
        ds.setConnectionTimeout(30000);
        ds.setMaxLifetime(1200000);
        return ds;
    }

    private static String first(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        return (b != null && !b.isBlank()) ? b : null;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s; // a literal '%' in the password
        }
    }
}
