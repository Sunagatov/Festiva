package com.festiva.friend.workflow;

import com.festiva.friend.entity.Friend;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
@Document(collection = "friend_workflow_sessions")
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("unused")
public class FriendWorkflowSession {

    @Id
    private long userId;

    private String pendingName;
    private String cardOrigin;
    private String draftToken;
    private Friend draft;
    private String pendingId;
    private boolean typedDate;
    private Integer pendingYear;
    private Integer pendingMonth;
    private Integer pendingDay;
    private int yearPageOffset;

    @Indexed(expireAfter = "1h")
    private LocalDateTime lastActivity;

    public void touch() {
        this.lastActivity = LocalDateTime.now();
    }
}
