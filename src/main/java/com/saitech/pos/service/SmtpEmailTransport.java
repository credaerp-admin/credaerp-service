package com.saitech.pos.service;

import com.saitech.pos.util.OwnerReportSettings;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

public class SmtpEmailTransport implements EmailTransport {
    @Override public void send(String messageId, String recipient, String subject, String body, List<Path> attachments) throws Exception {
        if (OwnerReportSettings.host().isBlank() || OwnerReportSettings.from().isBlank())
            throw new PermanentEmailException("SMTP is not configured (owner.report.smtp.host/from)");
        Properties p=new Properties(); p.put("mail.smtp.host",OwnerReportSettings.host()); p.put("mail.smtp.port",String.valueOf(OwnerReportSettings.port()));
        p.put("mail.smtp.auth",String.valueOf(!OwnerReportSettings.username().isBlank())); p.put("mail.smtp.starttls.enable","true");
        p.put("mail.smtp.starttls.required","true"); p.put("mail.smtp.connectiontimeout","10000"); p.put("mail.smtp.timeout","30000");
        p.put("mail.smtp.writetimeout","30000");
        Session s=Session.getInstance(p, !OwnerReportSettings.username().isBlank()?new Authenticator(){protected PasswordAuthentication getPasswordAuthentication(){return new PasswordAuthentication(OwnerReportSettings.username(),OwnerReportSettings.password());}}:null);
        MimeMessage m=new MimeMessage(s); m.setFrom(new InternetAddress(OwnerReportSettings.from(),OwnerReportSettings.senderName())); m.setRecipients(Message.RecipientType.TO,InternetAddress.parse(recipient));
        m.setSubject(subject,"UTF-8"); m.setHeader("Message-ID","<"+messageId+"@credaerp.local>");
        MimeMultipart multi=new MimeMultipart(); MimeBodyPart text=new MimeBodyPart(); text.setText(body,"UTF-8"); multi.addBodyPart(text);
        long max=(long)OwnerReportSettings.maxAttachmentMb()*1024*1024; long total=0;
        for(Path a:attachments){long size=Files.size(a);total+=size;if(total>max)throw new PermanentEmailException("Owner report attachments exceed configured size limit");MimeBodyPart part=new MimeBodyPart();part.attachFile(a.toFile());multi.addBodyPart(part);}
        m.setContent(multi);
        try {
            Transport.send(m);
        } catch (AuthenticationFailedException e) {
            throw new PermanentEmailException("SMTP authentication failed for " + OwnerReportSettings.username()
                    + " (535 Bad Credentials). If using Gmail, an App Password is required: " + e.getMessage());
        }
    }
    public static class PermanentEmailException extends Exception { public PermanentEmailException(String m){super(m);} }
}
