package com.clinic.billing;

import static com.clinic.billing.BillingModels.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class BillingAmountsTest {
    @Test void exactPaiseAndDiscount() {
        Amounts a=BillingAmounts.calculate(new CreateBill(1L,50_001L,List.of(new Charge("Dressing",3,5_033L)),1_500L));
        assertEquals(65_100,a.subtotalPaise());assertEquals(63_600,a.totalPaise());
        assertEquals(2,a.items().size());assertEquals(15_099,a.items().get(1).lineTotalPaise());
        assertEquals("Consultation fee",a.items().get(0).description());
    }
    @Test void emptyAdditionalChargesAccepted() {
        assertEquals(30000,BillingAmounts.calculate(new CreateBill(1L,30_000L,List.of(),0L)).totalPaise());
    }
    @Test void rejectsNegativeAndFullDiscount() {
        for(long discount:List.of(-1L,100L,101L))
            assertThrows(IllegalArgumentException.class,()->BillingAmounts.calculate(new CreateBill(1L,100L,List.of(),discount)));
    }
    @Test void rejectsBadQuantityAndFee() {
        assertThrows(IllegalArgumentException.class,()->BillingAmounts.calculate(new CreateBill(1L,0L,List.of(),0L)));
        assertThrows(IllegalArgumentException.class,()->BillingAmounts.calculate(new CreateBill(1L,100L,List.of(new Charge("Test",0,10L)),0L)));
        assertThrows(IllegalArgumentException.class,()->BillingAmounts.calculate(new CreateBill(1L,100L,List.of(new Charge(" ",1,10L)),0L)));
    }
    @Test void rejectsAmountsAboveLimit() {
        assertThrows(IllegalArgumentException.class,()->BillingAmounts.calculate(new CreateBill(1L,100L,List.of(new Charge("Test",100,MAX_PAISE)),0L)));
    }
    @Test void paymentReferenceIsOptionalAndNotCardNumber() {
        assertNull(BillingAmounts.reference(" ","CASH"));
        assertEquals("TEST-REF",BillingAmounts.reference(" TEST-REF ","UPI"));
        assertThrows(IllegalArgumentException.class,()->BillingAmounts.reference("4111 1111 1111 1111","CARD"));
        assertThrows(IllegalArgumentException.class,()->BillingAmounts.reference("test","CASH"));
    }
}
