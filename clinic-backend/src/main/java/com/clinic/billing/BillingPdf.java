package com.clinic.billing;

import static com.clinic.billing.BillingModels.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Dependency-free print-ready bill/receipt. Unsupported characters use browser print instead. */
public final class BillingPdf {
    private static final Charset WIN=Charset.forName("windows-1252");
    private BillingPdf() {}
    private record Line(String text,boolean bold) {}
    static String number(long id) { return String.format(Locale.ROOT,"BILL-%06d",id); }
    static String money(long paise) { return String.format(Locale.ROOT,"INR %d.%02d",paise/100,paise%100); }

    public static byte[] render(Bill bill) {
        String title=switch(bill.status()) {
            case "PAID" -> "PAYMENT RECEIPT";
            case "UNPAID" -> "CLINIC BILL - UNPAID";
            case "VOID" -> "VOID BILL - NOT PAYABLE";
            default -> throw new IllegalArgumentException("Unknown bill status.");
        };
        List<Line> lines=new ArrayList<>();
        add(lines,bill.clinicName(),true);
        add(lines,bill.clinicAddress(),false);
        if(bill.clinicPhone()!=null && !bill.clinicPhone().isBlank()) add(lines,"Phone: "+bill.clinicPhone(),false);
        lines.add(new Line("",false));
        add(lines,"Patient: "+bill.patientName(),true);
        add(lines,"Doctor: "+bill.doctorName(),false);
        add(lines,"Consultation date: "+bill.consultationDate()+" | Visit #"+bill.visitId(),false);
        add(lines,"Bill date: "+bill.issuedDate(),false);
        lines.add(new Line("",false));
        add(lines,"CHARGES",true);
        for(Item item:bill.items()) {
            add(lines,item.position()+". "+item.description(),true);
            add(lines,String.format(Locale.ROOT,"   %d x %s   =   %s",item.quantity(),money(item.unitPaise()),money(item.lineTotalPaise())),false);
        }
        lines.add(new Line("",false));
        add(lines,"Subtotal: "+money(bill.subtotalPaise()),false);
        add(lines,"Discount: "+money(bill.discountPaise()),false);
        add(lines,"TOTAL: "+money(bill.totalPaise()),true);
        if("PAID".equals(bill.status())) {
            add(lines,"Recorded payment: "+money(bill.totalPaise())+" | "+bill.paymentMethod(),true);
            add(lines,"Payment recorded: "+bill.paidAt(),false);
            if(bill.paymentReference()!=null) add(lines,"External reference: "+bill.paymentReference(),false);
            add(lines,"Balance due: INR 0.00",false);
        } else if("UNPAID".equals(bill.status())) {
            add(lines,"Outstanding: "+money(bill.totalPaise()),true);
        } else {
            add(lines,"VOID - No payment recorded; do not collect against this bill.",true);
            add(lines,"Reason: "+bill.voidReason(),false);
            add(lines,"Voided: "+bill.voidedAt(),false);
        }
        add(lines,"Clinic billing record. Payment details are recorded by clinic staff.",false);
        int perPage=41; int pages=Math.max(1,(lines.size()+perPage-1)/perPage);
        List<byte[]> objects=new ArrayList<>();
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        StringBuilder kids=new StringBuilder();
        for(int page=0;page<pages;page++) kids.append(5+page*2).append(" 0 R ");
        objects.add(ascii("<< /Type /Pages /Count "+pages+" /Kids ["+kids+"] >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Courier-Bold /Encoding /WinAnsiEncoding >>"));
        for(int page=0;page<pages;page++) {
            int contentId=6+page*2;
            objects.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents "+contentId+" 0 R >>"));
            StringBuilder stream=new StringBuilder("0.06 0.19 0.23 rg 0 765 595 77 re f\n0.09 0.49 0.45 rg 0 761 595 4 re f\n1 1 1 rg\n");
            draw(stream,title,42,805,16,true);
            draw(stream,number(bill.id())+"  |  "+bill.status(),42,781,11,false);
            stream.append("0.10 0.19 0.23 rg\n");
            int y=734;
            for(int j=page*perPage;j<Math.min(lines.size(),(page+1)*perPage);j++) {
                Line line=lines.get(j);
                draw(stream,line.text(),42,y,10,line.bold());
                y-=16;
            }
            stream.append("0.78 0.84 0.84 RG 42 42 m 553 42 l S\n");
            draw(stream,"ClinicFlow | "+number(bill.id())+" | Page "+(page+1)+" of "+pages,42,25,9,false);
            byte[] bytes=ascii(stream.toString());
            ByteArrayOutputStream obj=new ByteArrayOutputStream();
            obj.writeBytes(ascii("<< /Length "+bytes.length+" >>\nstream\n"));
            obj.writeBytes(bytes);obj.writeBytes(ascii("endstream"));objects.add(obj.toByteArray());
        }
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.writeBytes(ascii("%PDF-1.4\n"));
        List<Integer> offsets=new ArrayList<>();
        for(int i=0;i<objects.size();i++) {
            offsets.add(out.size());out.writeBytes(ascii((i+1)+" 0 obj\n"));
            out.writeBytes(objects.get(i));out.writeBytes(ascii("\nendobj\n"));
        }
        int xref=out.size();
        out.writeBytes(ascii("xref\n0 "+(objects.size()+1)+"\n0000000000 65535 f \n"));
        for(int offset:offsets) out.writeBytes(ascii(String.format(Locale.ROOT,"%010d 00000 n \n",offset)));
        out.writeBytes(ascii("trailer\n<< /Size "+(objects.size()+1)+" /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n"));
        return out.toByteArray();
    }
    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    private static void add(List<Line> lines,String text,boolean bold) {
        if(text==null||text.isBlank()) return;
        for(String original:text.replace("\r\n","\n").replace('\r','\n').split("\n",-1)) {
            String rest=original.replace("\t","    ");
            while(rest.length()>82) {
                int cut=rest.lastIndexOf(' ',82);
                if(cut<=0) cut=82;
                lines.add(new Line(rest.substring(0,cut),bold));
                rest=rest.substring(cut).stripLeading();
            }
            lines.add(new Line(rest,bold));
        }
    }
    private static void draw(StringBuilder out,String text,int x,int y,int size,boolean bold) {
        if(!WIN.newEncoder().canEncode(text)||text.codePoints().anyMatch(cp->Character.isISOControl(cp)||cp==0xAD||cp==0x7F))
            throw new IllegalArgumentException("Unsupported PDF characters.");
        out.append("BT /").append(bold?"F2":"F1").append(' ').append(size).append(" Tf ").append(x).append(' ').append(y).append(" Td (");
        for(byte b:text.getBytes(WIN)) out.append(String.format(Locale.ROOT,"\\%03o",b&255));
        out.append(") Tj ET\n");
    }
}
