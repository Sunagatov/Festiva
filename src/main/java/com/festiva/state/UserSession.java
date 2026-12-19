package com.festiva.state;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
@Document(collection = "user_sessions")
@NoArgsConstructor
@SuppressWarnings("unused")
public class UserSession {
    
    @Id
    private long userId;
    
    private BotState state = BotState.IDLE;

    private String lastSearchQuery;
    private String pendingEvent;

    // Destructive prompts must be reopened after a restart or session eviction.
    @lombok.Getter(lombok.AccessLevel.PACKAGE)
    @lombok.Setter(lombok.AccessLevel.PACKAGE)
    @org.springframework.data.annotation.Transient
    private String pendingRemoval;
    
    @Indexed(expireAfter = "1h")
    private LocalDateTime lastActivity;
    
    public void touch() {
        this.lastActivity = LocalDateTime.now();
    }
}
