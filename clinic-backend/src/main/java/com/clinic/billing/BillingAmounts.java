package com.clinic.billing;

import static com.clinic.billing.BillingModels.*;
import java.util.ArrayList;
import java.util.List;

/** All money is integer paise; no floating point or silently rounded charges. */
final class BillingAmounts {
    private BillingAmounts() {}
    static Amounts calculate(CreateBill input) {
        if (input==null || input.consultationFeePaise()==null || input.discountPaise()==null ||
            input.additionalCharges()==null || input.additionalCharges().size()>10)
            throw new IllegalArgumentException("Enter a consultation fee, valid charges and discount.");
        long fee=input.consultationFeePaise();
        if(fee<1 || fee>MAX_PAISE) throw new IllegalArgumentException("Consultation fee must be positive and within the bill limit.");
        List<Item> items=new ArrayList<>();
        items.add(new Item(1,"Consultation fee",1,fee,fee));
        long subtotal=fee;
        for (Charge charge:input.additionalCharges()) {
            if(charge==null || charge.description()==null || charge.description().isBlank() ||
                charge.description().length()>120 || charge.quantity()==null || charge.quantity()<1 ||
                charge.quantity()>100 || charge.unitPaise()==null || charge.unitPaise()<1 || charge.unitPaise()>MAX_PAISE)
                throw new IllegalArgumentException("Each additional charge needs a description, quantity and positive price.");
            long amount=Math.multiplyExact(charge.quantity().longValue(),charge.unitPaise());
            subtotal=Math.addExact(subtotal,amount);
            if(subtotal>MAX_PAISE) throw new IllegalArgumentException("Bill exceeds the supported amount limit.");
            items.add(new Item(items.size()+1,charge.description().strip(),charge.quantity(),charge.unitPaise(),amount));
        }
        long discount=input.discountPaise();
        if(discount<0 || discount>=subtotal) throw new IllegalArgumentException("Discount must be non-negative and less than subtotal.");
        return new Amounts(List.copyOf(items),subtotal,discount,subtotal-discount);
    }
    static String reference(String ref, String method) {
        if(ref==null || ref.isBlank()) return null;
        String trimmed=ref.strip();
        if ("CASH".equals(method)) throw new IllegalArgumentException("Cash payments do not require an electronic transaction reference.");
        if(trimmed.length()>80 || trimmed.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Enter a short transaction reference only.");
        // Avoid storing complete card PAN-like strings, including common separators.
        if(trimmed.replaceAll("[ -]","").matches(".*[0-9]{13,19}.*"))
            throw new IllegalArgumentException("Do not enter card numbers. Use a short external transaction reference.");
        return trimmed;
    }
}
