package com.clinic.delivery;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Explicit client routes only. Never forward API requests to the SPA shell. */
@Controller
public class BrowserPages {
    public static final String[] PUBLIC_PAGES = {
        "/", "/login", "/patients", "/doctors", "/appointments", "/queue",
        "/visits", "/billing", "/reports", "/staff", "/settings", "/waiting-room",
        "/index.html", "/assets/**", "/favicon.ico"
    };

    @GetMapping({"/", "/login", "/patients", "/doctors", "/appointments", "/queue",
        "/visits", "/billing", "/reports", "/staff", "/settings", "/waiting-room"})
    public String shell() {
        return "forward:/index.html";
    }
}
