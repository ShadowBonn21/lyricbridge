package com.lyricbridge.app;

import java.util.ArrayList;
import java.util.List;

/** Offline regression checks for parsing, matching and lyric normalization. */
public final class CoreTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        try {
            testLrcParsing();
            testMatching();
            testNormalization();
            testProviderExtraction();
        } catch (Throwable t) {
            failed++;
            System.out.println("FAIL exception: " + t);
            t.printStackTrace(System.out);
        }
        System.out.println("CoreTest: passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testLrcParsing() {
        List<Lrc.Line> l = Lrc.parse("[00:01.00][00:02.50]two\r\n[00:00.20]one\r\n[bad]x");
        check("multi timestamps count", l.size() == 3);
        check("timestamps sorted", l.get(0).timeMs == 200 && l.get(1).timeMs == 1000
                && l.get(2).timeMs == 2500);
        check("multi timestamp text", l.get(1).text.equals("two") && l.get(2).text.equals("two"));

        List<Lrc.Line> off = Lrc.parse("[offset:+500]\n[00:10.00]A\n[00:02.00]B");
        check("positive offset", off.get(0).timeMs == 2500 && off.get(1).timeMs == 10500);
        List<Lrc.Line> neg = Lrc.parse("[offset:-5000]\n[00:01.00]A");
        check("negative offset clamps to zero", neg.size() == 1 && neg.get(0).timeMs == 0);
        check("indexAt before first", Lrc.indexAt(off, 100) == -1);
        check("indexAt exact", Lrc.indexAt(off, 2500) == 0);
        check("indexAt after last", Lrc.indexAt(off, 99999) == 1);
        check("empty raw", Lrc.parse("plain text").isEmpty());
    }

    private static void testMatching() {
        check("exact title normalized", LyricsApi.titleMatches("Song!", "song"));
        check("edition suffix allowed", LyricsApi.titleMatches("Song (Remastered)", "Song"));
        check("feat artist allowed", LyricsApi.titleMatches("Artist feat. Guest", "Artist"));
        check("prefix is NOT a match", !LyricsApi.titleMatches("Love", "Love Story"));
        check("short prefix is NOT a match", !LyricsApi.titleMatches("Go", "Goodbye"));
        check("different parts are NOT a match",
                !LyricsApi.titleMatches("Song (Part 1)", "Song (Part 2)"));
        check("different editions are NOT a match",
                !LyricsApi.titleMatches("Song (Live)", "Song (Remastered)"));

        String song = "[{\"syncedLyrics\":\"[00:01.00]line\",\"trackName\":\"Song\"," +
                "\"artistName\":\"Artist\",\"duration\":200.3}]";
        check("pickBest same title/artist/duration",
                "[00:01.00]line".equals(LyricsApi.pickBest(song, "Song", "Artist", 200)));
        check("pickBest rejects wrong artist",
                LyricsApi.pickBest(song, "Song", "Other", 200) == null);
        check("pickBest rejects Love Story for Love",
                LyricsApi.pickBest(song.replace("Song", "Love Story"), "Love", "Artist", 200) == null);
        check("pickBest missing artist + duration",
                "[00:01.00]line".equals(LyricsApi.pickBest(song, "Song", "", 200)));
        check("pickBest missing artist without duration refuses",
                LyricsApi.pickBest(song, "Song", "", 0) == null);
        check("pickBest duration outside tolerance",
                LyricsApi.pickBest(song, "Song", "Artist", 207) == null);
    }

    private static void testNormalization() {
        List<Lrc.Line> out = new ArrayList<>();
        String raw = "[00:20.00]First real line\n[00:25.00]Second line";
        String n = MediaListener.normalizedForDisplay(raw, "Title", out);
        check("normalized not null", n != null && !out.isEmpty());
        check("intro title at zero", out.get(0).timeMs == 0 && out.get(0).text.equals("Title"));
        check("title repeated at 800ms to trigger panel",
                out.get(1).timeMs == 800 && out.get(1).text.equals("Title"));
        check("no duplicate first-line preview", out.get(2).timeMs == 20000
                && out.get(2).text.equals("First real line"));
        check("first line only once", countText(out, "First real line") == 1);
        check("second line preserved", hasLine(out, 25000, "Second line"));

        out.clear();
        MediaListener.normalizedForDisplay("[00:00.00]Starts now\n[00:10.00]Next", "Title", out);
        check("zero-start keeps lyric at zero", out.size() == 3
                && out.get(0).timeMs == 0 && out.get(1).timeMs == 0
                && out.get(1).text.equals("Starts now") && out.get(2).timeMs == 10000);

        out.clear();
        MediaListener.normalizedForDisplay("[00:00.30]A\n[00:00.40]B\n[00:00.60]C", "Title", out);
        check("early multiple lines preserved in order", out.size() == 4
                && out.get(0).timeMs == 0 && out.get(0).text.equals("Title")
                && out.get(1).timeMs == 300 && out.get(1).text.equals("A")
                && out.get(2).timeMs == 400 && out.get(2).text.equals("B")
                && out.get(3).timeMs == 600 && out.get(3).text.equals("C"));

        out.clear();
        check("invalid LRC returns null",
                MediaListener.normalizedForDisplay("not timed", "Title", out) == null && out.isEmpty());
    }

    private static void testProviderExtraction() {
        String json = "{\"lyric\":\"[00:01.00]from-json\"}";
        check("JSON lyric extracted", "[00:01.00]from-json".equals(Providers.extractLrc(json)));
        check("raw LRC accepted", "[00:01.00]raw".equals(Providers.extractLrc("[00:01.00]raw")));
        check("HTML rejected by synced validation", !Providers.isSynced("<html>oops</html>"));
    }

    private static boolean hasLine(List<Lrc.Line> lines, long ms, String text) {
        for (Lrc.Line l : lines) {
            if (l.timeMs == ms && l.text.equals(text)) {
                return true;
            }
        }
        return false;
    }

    private static int countText(List<Lrc.Line> lines, String text) {
        int n = 0;
        for (Lrc.Line l : lines) {
            if (l.text.equals(text)) {
                n++;
            }
        }
        return n;
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("PASS " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }
}
