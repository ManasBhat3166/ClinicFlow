package com.clinic.prescription;

import static com.clinic.prescription.PrescriptionModels.*;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

class PrescriptionPdfTest {
    private Prescription sample(String name, String status, List<Medicine> items) {
        return new Prescription(1,2,status,1,null,"Demo instructions","2026-12-16",
            "Demo clinic","Demo address",null,"Demo doctor",null,name,items);
    }
    private Medicine medicine(String name) {
        return new Medicine(name,"TEST dose","TEST frequency","TEST route","TEST duration","");
    }
    @Test void validPdfAndMoreThanOnePage() {
        List<Medicine> items = Collections.nCopies(20,medicine("TEST ONLY"));
        byte[] bytes = PrescriptionPdf.render(sample("Demo patient","FINALIZED",items));
        String pdf = new String(bytes, StandardCharsets.US_ASCII);
        assertTrue(pdf.startsWith("%PDF-1.4"));
        assertTrue(pdf.contains("/Count 4") || pdf.contains("/Count 5"));
        int xref = Integer.parseInt(pdf.split("startxref\\n")[1].split("\\n")[0]);
        assertEquals("xref",pdf.substring(xref,xref+4));
    }
    @Test void draftCannotExport() {
        assertThrows(IllegalArgumentException.class, () ->
            PrescriptionPdf.render(sample("Demo","DRAFT",List.of(medicine("Test")))));
    }
    @Test void unicodeCannotBeSilentlyReplaced() {
        assertThrows(IllegalArgumentException.class, () ->
            PrescriptionPdf.render(sample("नमुना","FINALIZED",List.of(medicine("Test")))));
    }
    @Test void pdfSyntaxInTextIsEscaped() {
        String pdf = new String(PrescriptionPdf.render(sample("Demo ) Tj ET","FINALIZED",List.of(medicine("Test")))),StandardCharsets.US_ASCII);
        assertFalse(pdf.contains("Demo ) Tj ET"));
        assertTrue(pdf.contains("\\104\\145\\155\\157"));
    }
}
