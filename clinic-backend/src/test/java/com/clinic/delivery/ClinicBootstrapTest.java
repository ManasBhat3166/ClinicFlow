package com.clinic.delivery;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClinicBootstrapTest {
    @Test void bootstrapAcceptsOnlyNewDeploymentDatabaseNames() {
        assertTrue(ClinicBootstrap.validDatabase("mediqueue_demo_20261217_a1"));
        assertTrue(ClinicBootstrap.validDatabase("mediqueue_clinic_20261217_a2"));
        for(String name:new String[]{"clinic_db","postgres","clinicflow_phase9_test","mediqueue_demo_","mediqueue_demo_a;DROP","mediqueue_demo_a-b","mediqueue_clinic_"+ "x".repeat(36)})
            assertFalse(ClinicBootstrap.validDatabase(name),name);
        assertFalse(ClinicBootstrap.validDatabase(null));
    }
    @Test void ownerMobileAndPasswordValidationMatchesStaffPolicy() {
        assertTrue(ClinicBootstrap.validMobile("0000000901"));
        assertFalse(ClinicBootstrap.validMobile("123"));
        assertFalse(ClinicBootstrap.validMobile("+919999999999"));
        assertTrue(ClinicBootstrap.validPassword("synthetic-long-password"));
        assertTrue(ClinicBootstrap.validPassword("é".repeat(36)));
        assertFalse(ClinicBootstrap.validPassword("short"));
        assertFalse(ClinicBootstrap.validPassword("é".repeat(37)));
        assertFalse(ClinicBootstrap.validPassword(" ".repeat(16)));
    }
    @Test void browserShellHasNoApiWildcard() {
        assertEquals("forward:/index.html",new BrowserPages().shell());
        for(String page:BrowserPages.PUBLIC_PAGES) {
            assertFalse(page.startsWith("/api"));
            assertNotEquals("/**",page);
        }
    }
}
