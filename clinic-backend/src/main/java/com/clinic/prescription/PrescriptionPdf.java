package com.clinic.prescription;

import static com.clinic.prescription.PrescriptionModels.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small dependency-free, paginated PDF export. Strict WinAnsi encoding: never
 * silently replaces unsupported clinical characters. Use browser print for Unicode. */
public final class PrescriptionPdf {
    private static final Charset WIN = Charset.forName("windows-1252");
    private PrescriptionPdf() {}
    private record Line(String text, boolean heading) {}

    public static byte[] render(Prescription p) {
        if (!"FINALIZED".equals(p.status())) throw new IllegalArgumentException("Not finalized");
        List<Line> lines = new ArrayList<>();
        add(lines,"Clinic: "+p.clinicName(),true);
        add(lines,p.clinicAddress(),false);
        add(lines,p.clinicPhone()==null ? "" : "Phone: "+p.clinicPhone(),false);
        add(lines,"Patient: "+p.patientName(),true);
        add(lines,"Doctor: "+p.doctorName(),true);
        add(lines,p.doctorSpecialization(),false);
        add(lines,"Prescription #"+p.id()+" | Visit #"+p.visitId(),false);
        add(lines,"Issued: "+p.issuedAt(),false);
        add(lines,"MEDICINES",true);
        int i=0;
        for (Medicine m:p.medicines()) {
            add(lines,(++i)+". "+m.medicineName(),true);
            add(lines,"Dosage: "+m.dosage(),false);
            add(lines,"Frequency: "+m.frequency(),false);
            add(lines,"Route: "+m.route(),false);
            add(lines,"Duration: "+m.duration(),false);
            add(lines,"Instructions: "+m.instructions(),false);
            lines.add(new Line("",false));
        }
        add(lines,"GENERAL INSTRUCTIONS",true);
        add(lines,p.generalInstructions(),false);
        add(lines,"Follow-up: "+(p.followUpDate()==null ? "Not specified" : p.followUpDate()),false);
        add(lines,"Recorded by: "+p.doctorName(),false);
        add(lines,"DEMO ONLY - not a signed or validated medical prescription.",true);

        int perPage=43, pages=Math.max(1,(lines.size()+perPage-1)/perPage);
        List<byte[]> objects=new ArrayList<>();
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        StringBuilder children=new StringBuilder();
        for(int page=0;page<pages;page++) children.append(5+page*2).append(" 0 R ");
        objects.add(ascii("<< /Type /Pages /Count "+pages+" /Kids ["+children+"] >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Courier-Bold /Encoding /WinAnsiEncoding >>"));
        for(int page=0;page<pages;page++) {
            int contentId=6+page*2;
            objects.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                +"/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents "+contentId+" 0 R >>"));
            StringBuilder stream=new StringBuilder("0.06 0.24 0.28 rg 0 765 595 77 re f\n");
            stream.append("1 1 1 rg\n");
            draw(stream,"CLINICFLOW | PRESCRIPTION",42,806,17,true);
            draw(stream,"DEMO ONLY",42,781,11,true);
            stream.append("0.12 0.17 0.20 rg\n");
            int y=738;
            for(int j=page*perPage;j<Math.min(lines.size(),(page+1)*perPage);j++) {
                Line line=lines.get(j);
                draw(stream,line.text(),42,y,10,line.heading());
                y-=16;
            }
            stream.append("0.78 0.84 0.84 RG 42 42 m 553 42 l S\n");
            draw(stream,"ClinicFlow  |  Page "+(page+1)+" of "+pages,42,25,9,false);
            byte[] bytes=ascii(stream.toString());
            ByteArrayOutputStream obj=new ByteArrayOutputStream();
            obj.writeBytes(ascii("<< /Length "+bytes.length+" >>\nstream\n"));
            obj.writeBytes(bytes);
            obj.writeBytes(ascii("endstream"));
            objects.add(obj.toByteArray());
        }
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.writeBytes(ascii("%PDF-1.4\n"));
        List<Integer> offsets=new ArrayList<>();
        for(int iObj=0;iObj<objects.size();iObj++) {
            offsets.add(out.size());
            out.writeBytes(ascii((iObj+1)+" 0 obj\n"));
            out.writeBytes(objects.get(iObj));
            out.writeBytes(ascii("\nendobj\n"));
        }
        int xref=out.size();
        out.writeBytes(ascii("xref\n0 "+(objects.size()+1)+"\n0000000000 65535 f \n"));
        for (int offset:offsets) out.writeBytes(ascii(String.format(Locale.ROOT,"%010d 00000 n \n",offset)));
        out.writeBytes(ascii("trailer\n<< /Size "+(objects.size()+1)+" /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n"));
        return out.toByteArray();
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    private static void add(List<Line> lines,String s,boolean heading) {
        if (s==null || s.isBlank()) return;
        // Preserve explicit line breaks; wrap every 82 characters including long words.
        for(String original:s.replace("\r\n","\n").replace('\r','\n').split("\n",-1)) {
            String remaining=original.replace("\t","    ");
            while (remaining.length()>82) {
                int cut=remaining.lastIndexOf(' ',82);
                if(cut<=0) cut=82;
                lines.add(new Line(remaining.substring(0,cut),heading));
                remaining=remaining.substring(cut);
                if(remaining.startsWith(" ")) remaining=remaining.substring(1);
            }
            lines.add(new Line(remaining,heading));
        }
    }

    private static void draw(StringBuilder out,String s,int x,int y,int size,boolean bold) {
        if (!WIN.newEncoder().canEncode(s) || s.codePoints().anyMatch(cp -> Character.isISOControl(cp)
            || cp==0xAD || cp==0x7F)) throw new IllegalArgumentException("Unsupported PDF character");
        out.append("BT /").append(bold?"F2":"F1").append(' ').append(size)
            .append(" Tf ").append(x).append(' ').append(y).append(" Td (");
        for(byte b:s.getBytes(WIN)) {
            // Encode every byte in octal to prevent PDF syntax injection.
            out.append(String.format(Locale.ROOT,"\\%03o",b&255));
        }
        out.append(") Tj ET\n");
    }
}
