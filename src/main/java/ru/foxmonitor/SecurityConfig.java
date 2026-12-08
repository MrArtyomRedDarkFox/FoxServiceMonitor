package ru.foxmonitor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean PasswordEncoder encoder() { return new BCryptPasswordEncoder(); }
    @Bean UserDetailsService users(JdbcTemplate db) {
        return name -> db.query("SELECT username,password_hash,role FROM users WHERE username=?",
            (r,n) -> User.withUsername(r.getString(1)).password(r.getString(2)).roles(r.getString(3)).build(), name)
            .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
    }
    @Bean ApplicationRunner seedUsers(JdbcTemplate db, PasswordEncoder encoder,
        @Value("${monitor.admin-password}") String admin, @Value("${monitor.reader-password}") String reader) {
        return args -> {
            if (admin.length()<12 || reader.length()<12 || admin.equals(reader))
                throw new IllegalStateException("Use different passwords of at least 12 characters");
            db.update("INSERT INTO users(username,password_hash,role) VALUES (?,?,?) ON CONFLICT(username) DO NOTHING", "admin",encoder.encode(admin),"ADMIN");
            db.update("INSERT INTO users(username,password_hash,role) VALUES (?,?,?) ON CONFLICT(username) DO NOTHING", "reader",encoder.encode(reader),"USER");
        };
    }
    @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.requestMatchers("/actuator/health").permitAll()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/**").hasAnyRole("ADMIN","USER")
                .anyRequest().denyAll())
            .httpBasic(Customizer.withDefaults()).build();
    }
}
