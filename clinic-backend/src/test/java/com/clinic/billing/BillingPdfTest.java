package com.clinic.billing;

import static com.clinic.billing.BillingModels.*;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class BillingPdfTest {
    static Bill bill(String status,String name,List<Item> items) {
        return new Bill(1,2,3,name,"Synthetic doctor","Synthetic clinic","Test address",null,
            LocalDate.of(2026,12,16),LocalDate.of(2026,12,16),"2026-12-16 12:00:00+05:30",50000,0,50000,status,1,
            "PAID".equals(status)?"CASH":null,null,"PAID".equals(status)?"2026-12-16 12:10:00+05:30":null,
            "VOID".equals(status)?"Synthetic correction":null,"VOID".equals(status)?"2026-12-16 12:10:00+05:30":null,items);
    }
    @Test void validPdfHeaderTrailerAndOffset() {
        byte[] bytes=BillingPdf.render(bill("PAID","Synthetic patient",List.of(new Item(1,"Consultation fee",1,50000,50000))));
        String pdf=new String(bytes,StandardCharsets.US_ASCII);
        assertTrue(pdf.startsWith("%PDF-1.4"));assertTrue(pdf.endsWith("%%EOF\n"));
        var match=Pattern.compile("startxref\\n(\\d+)").matcher(pdf);assertTrue(match.find());
        assertEquals("xref",pdf.substring(Integer.parseInt(match.group(1)),Integer.parseInt(match.group(1))+4));
    }
    @Test void unicodeNeverSilentlyReplaced() {
        assertThrows(IllegalArgumentException.class,()->BillingPdf.render(bill("UNPAID","मराठी",List.of())));
    }
    @Test void amountsFormattedWithoutRounding() {
        assertEquals("INR 500.01",BillingPdf.money(50001));
        assertEquals("BILL-000007",BillingPdf.number(7));
    }
    @Test void allDocumentStatesRenderable() {
        for(String status:List.of("UNPAID","PAID","VOID"))
            assertTrue(BillingPdf.render(bill(status,"Synthetic patient",List.of(new Item(1,"Consultation fee",1,50000,50000)))).length>1000);
    }
}
