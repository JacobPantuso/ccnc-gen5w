package dev.ccnc.voice;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * On the computer, for tts/prerender.py: each reply on stdin (one per line) as the sentences the app will say, one per
 * line on stdout: "key<TAB>phonemes". The key (Phonemes.key) is what the app looks the sound up by; the phonemes are
 * what Kokoro reads to make it (sentences that sound the same share one sound).
 *     java -cp <classes> dev.ccnc.voice.Ipa lexicon.bin < replies.txt
 *     java -cp <classes> dev.ccnc.voice.Ipa --pieces < replies.txt     only "key<TAB>piece", for another language
 */
public final class Ipa {
    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        PrintStream out = new PrintStream(System.out, true, "UTF-8");
        if (args[0].equals("--pieces")) {   // another language (tts/ipa_fr.py makes the phonemes): "key<TAB>piece"
            for (String line; (line = in.readLine()) != null; )
                for (String s : Phonemes.pieces(line)) if (!s.trim().isEmpty()) out.println(Phonemes.key(s) + "\t" + s);
            return;
        }
        Phonemes p = new Phonemes(Files.readAllBytes(Paths.get(args[0])));
        for (String line; (line = in.readLine()) != null; ) {
            for (String s : Phonemes.pieces(line)) {
                String ipa = p.ipa(s);
                if (!ipa.isEmpty()) out.println(Phonemes.key(s) + "\t" + ipa);
            }
        }
    }
}
