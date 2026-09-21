package org.example.vehicles_rental.controller;

import lombok.RequiredArgsConstructor;
import org.example.vehicles_rental.service.TelegramBotService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/telegram")
@RequiredArgsConstructor
public class TelegramWebhookController {

    private final TelegramBotService telegramBotService;

    @PostMapping("/webhook")
    public ResponseEntity<String> webhook(
            @RequestBody Map<String, Object> update) {

        try {

            System.out.println("=================================");
            System.out.println("TELEGRAM WEBHOOK RECEIVED");
            System.out.println(update);

            // Get message
            Object messageObject = update.get("message");

            if (!(messageObject instanceof Map<?, ?> message)) {
                return ResponseEntity.ok("OK");
            }

            // Get chat
            Object chatObject = message.get("chat");

            if (!(chatObject instanceof Map<?, ?> chat)) {
                return ResponseEntity.ok("OK");
            }

            // Get chat ID
            Object chatIdObject = chat.get("id");

            if (!(chatIdObject instanceof Number chatIdNumber)) {
                return ResponseEntity.ok("OK");
            }

            Long chatId = chatIdNumber.longValue();

            // Get message text
            String text = null;

            Object textObject = message.get("text");

            if (textObject != null) {
                text = textObject.toString();
            }

            System.out.println("Chat ID: " + chatId);
            System.out.println("Message: " + text);

            // Process Telegram message
            telegramBotService.processUpdate(text, chatId);

            System.out.println("=================================");

            return ResponseEntity.ok("OK");

        } catch (Exception e) {

            System.out.println(
                    "Telegram webhook error: "
                            + e.getMessage()
            );

            return ResponseEntity.ok("OK");
        }
    }
}