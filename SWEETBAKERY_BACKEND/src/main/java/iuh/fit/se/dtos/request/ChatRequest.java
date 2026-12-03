package iuh.fit.se.dtos.request;

import lombok.Data;

import java.util.List;

@Data
public class ChatRequest {
    private String message;

    /** Các tin nhắn trước đó trong cuộc trò chuyện (để AI nhớ ngữ cảnh). */
    private List<ChatTurn> history;

    @Data
    public static class ChatTurn {
        /** "user" hoặc "bot" */
        private String role;
        private String text;
    }
}
