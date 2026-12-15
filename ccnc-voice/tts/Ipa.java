package dev.ccnc.voice;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * On the computer, for tts/prerender.py: each reply on stdin (one per line) as the sentences the app will say, one per
 * line on stdout: its phonemes, exactly as Phonemes makes them on the unit (they are the key the app looks sounds up by).
 *     java -cp <classes> dev.ccnc.voice.Ipa lexicon.bin < replies.txt
 */
public final class Ipa {
    public static void main(String[] args) throws Exception {
        Phonemes p = new Phonemes(Files.readAllBytes(Paths.get(args[0])));
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        PrintStream out = new PrintStream(System.out, true, "UTF-8");
        for (String line; (line = in.readLine()) != null; ) {
            for (String s : Phonemes.sentences(line)) {
                String ipa = p.ipa(s);
                if (!ipa.isEmpty()) out.println(ipa);
            }
        }
    }
}
