package ant.utils;

import ant.wait.AntWait;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/** Local synthetic deliveries only. No transport, account or background task. */
public final class AntInbox {
    private final ArrayList<Message> messages = new ArrayList<>();

    public synchronized int mark() { return messages.size(); }

    public synchronized void deliver(String recipient, String subject, String body) {
        if (recipient.isBlank() || subject.isBlank()) throw new IllegalArgumentException("Missing message label");
        messages.add(new Message(recipient, subject, Objects.requireNonNull(body)));
    }

    /** First exact recipient and subject match after the supplied watermark. Does not consume it. */
    public Message await(String recipient, String subject, int after, Duration timeout) throws TimeoutException {
        if (after < 0 || after > mark()) throw new IllegalArgumentException("Invalid inbox position");
        if (recipient.isBlank() || subject.isBlank()) throw new IllegalArgumentException("Missing message label");
        var cursor = new Object() {
            int next = after;
            Message found;

            boolean scan() {
                synchronized (AntInbox.this) {
                    while (next < messages.size()) {
                        var message = messages.get(next++);
                        if (recipient.equals(message.recipient) && subject.equals(message.subject)) {
                            found = message;
                            return true;
                        }
                    }
                    return false;
                }
            }
        };
        if (!AntWait.until(cursor::scan, timeout, Duration.ofMillis(10))) {
            throw new TimeoutException("Synthetic message did not arrive within the timeout");
        }
        return cursor.found;
    }

    public static final class Message {
        private final String recipient, subject, body;

        private Message(String recipient, String subject, String body) {
            this.recipient = recipient;
            this.subject = subject;
            this.body = body;
        }

        public String body() { return body; }

        public String otp(int digits) {
            if (digits < 1 || digits > 32) throw new IllegalArgumentException("Invalid synthetic code length");
            var match = Pattern.compile("(?<![0-9])[0-9]{" + digits + "}(?![0-9])").matcher(body);
            if (!match.find()) throw new IllegalStateException("No matching synthetic code");
            String code = match.group();
            if (match.find()) throw new IllegalStateException("Ambiguous synthetic code");
            return code;
        }
    }
}
