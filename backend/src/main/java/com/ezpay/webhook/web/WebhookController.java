package com.ezpay.webhook.web;

import com.ezpay.webhook.dto.WebhookAckResponse;
import com.ezpay.webhook.service.WebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/webhooks")
@RequiredArgsConstructor
@Tag(name = "Webhooks", description = "HMAC-SHA256 verified asynchronous gateway callbacks")
public class WebhookController {

    private final WebhookService webhookService;

    @PostMapping(value = "/{gateway}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Receive signed gateway webhook. Sign '{X-Timestamp}.{rawBody}' with HMAC-SHA256 hex in X-Signature.")
    public WebhookAckResponse receive(
            @PathVariable String gateway,
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestBody String rawBody
    ) {
        return webhookService.processWebhook(gateway, signature, timestamp, rawBody);
    }
}
