package net.oussama.credit;

import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
class CreditApi {
    private final Credits credits;
    private final TelegramTools telegram;

    CreditApi(Credits credits, TelegramTools telegram) {
        this.credits = credits;
        this.telegram = telegram;
    }

    @PostMapping("/credits")
    @ResponseStatus(HttpStatus.CREATED)
    Credits.Credit submit(@AuthenticationPrincipal Jwt jwt, @RequestBody Credits.Request input) {
        return credits.submit(jwt.getSubject(), input, "ANGULAR", null);
    }

    @GetMapping("/credits")
    List<Credits.Credit> own(@AuthenticationPrincipal Jwt jwt) {
        return credits.own(jwt.getSubject());
    }

    @GetMapping("/credits/{reference}")
    Credits.Credit own(@AuthenticationPrincipal Jwt jwt, @PathVariable String reference) {
        return credits.own(reference, jwt.getSubject());
    }

    @PostMapping("/telegram-link")
    TelegramTools.Code link(@AuthenticationPrincipal Jwt jwt) {
        return telegram.issue(jwt.getSubject());
    }

    @GetMapping("/advisor/credits")
    List<Credits.Credit> all(@RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate to) {
        return credits.list(from, to);
    }

    @GetMapping("/advisor/dashboard")
    Credits.Dashboard dashboard(@RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate to) {
        return credits.dashboard(from, to);
    }

    @PostMapping("/advisor/credits/{reference}/decision")
    Credits.Credit decide(@PathVariable String reference, @RequestBody Credits.Decision decision) {
        return credits.decide(reference, decision);
    }
}
