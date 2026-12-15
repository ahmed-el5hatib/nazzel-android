package app.nazzel.android;

/**
 * yt-dlp's words, in Arabic, with the one thing worth doing next.
 *
 * The desktop app translates its engine errors the same way: the raw line stays
 * in the log for anyone who wants it, and the row says what happened in a
 * sentence a person can act on. The action is deliberately small - update the
 * engine, try again, or nothing - because a suggestion that is wrong is worse
 * than none.
 */
public final class Errors {

    public static final String UPDATE = "update";
    public static final String RETRY = "retry";
    public static final String NONE = "none";

    public static final class Message {
        public final String text;
        public final String action;

        Message(String text, String action) {
            this.text = text;
            this.action = action;
        }
    }

    private Errors() {}

    public static Message translate(String raw) {
        String text = raw == null ? "" : raw;
        String lower = text.toLowerCase();

        if (lower.contains("sign in to confirm") || lower.contains("not a bot")) {
            return new Message("يوتيوب طلب تأكيد إنك مش بوت. تحديث yt-dlp بيحل ده غالبًا.", UPDATE);
        }
        if (lower.contains("ffmpeg") || lower.contains("merging")) {
            return new Message("الموقع بيقدّم الصوت والصورة منفصلين، والدمج محتاج ffmpeg. جرّب تحديث الأدوات.", UPDATE);
        }
        if (lower.contains("requested format is not available") || lower.contains("no video formats found")) {
            return new Message("الجودة المطلوبة مش متاحة للرابط ده. جرّب تاني أو اختار جودة أقل.", RETRY);
        }
        if (lower.contains("unable to extract") || lower.contains("unsupported url")) {
            return new Message("الموقع ده اتغيّر ومحتاج yt-dlp أحدث.", UPDATE);
        }
        if (lower.contains("private video") || lower.contains("this video is private")) {
            return new Message("الفيديو خاص — مش متاح للتحميل.", NONE);
        }
        if (lower.contains("not available in your country") || lower.contains("geo")) {
            return new Message("الفيديو مقفول في بلدك.", NONE);
        }
        if (lower.contains("video unavailable") || lower.contains("has been removed")) {
            return new Message("الفيديو مش موجود — اتمسح أو الرابط غلط.", NONE);
        }
        if (lower.contains("http error 404")) {
            return new Message("الملف مش موجود على السيرفر (404).", NONE);
        }
        if (lower.contains("http error 403") || lower.contains("forbidden")) {
            return new Message("الموقع رفض الطلب (403). جرّب تاني بعد شوية.", RETRY);
        }
        if (lower.contains("no space left") || lower.contains("enospc")) {
            return new Message("مفيش مساحة كفاية على الجهاز.", NONE);
        }
        if (lower.contains("timed out") || lower.contains("timeout") || lower.contains("connection reset")
                || lower.contains("temporary failure") || lower.contains("unable to download webpage")) {
            return new Message("النت قطع أثناء التنزيل. جرّب تاني — بيكمّل من مكانه.", RETRY);
        }
        return new Message("التنزيل فشل. جرّب تاني، ولو كرر يبقى تحديث yt-dlp.", RETRY);
    }
}
