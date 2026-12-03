package iuh.fit.se.controllers;

import iuh.fit.se.dtos.request.ChatRequest;
import iuh.fit.se.dtos.response.ChatResponse;
import iuh.fit.se.services.ChatService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat")
// CORS đã cấu hình chung trong SecurityConfig

public class ChatController {

    @Autowired
    private ChatService chatService;

    @PostMapping
    public ResponseEntity<ChatResponse> chat(@RequestBody ChatRequest request) {
        if (request == null || request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(new ChatResponse("Vui lòng nhập nội dung tin nhắn."));
        }
        // Service luôn trả về câu trả lời thân thiện (kể cả khi AI lỗi), không ném exception ra ngoài
        return ResponseEntity.ok(chatService.generateResponse(request));
    }
}