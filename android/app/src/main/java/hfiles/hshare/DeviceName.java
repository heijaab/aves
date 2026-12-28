package hfiles.hshare;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** A local display name, independent of the device model and network address. */
final class DeviceName {
    private static final String[] WORDS = ("Nova Lunar Pixel Neon Aero Orion Echo Atlas Solar Vega Ocean Arctic Azure Indigo Prism Aspen Halo Cosmic Polar Sky Onyx Mint Jade Coral Amber Drift Cobalt Gold Silver Frost River Blue Dusk Dawn Velvet Alpine Ember Sage Storm Mist Bright Swift Brave Quiet").split(" ");
    private static final String[] ANIMALS = ("Panda Fox Owl Tiger Lion Bear Deer Wolf Rabbit Otter Dolphin Hawk Eagle Robin " +
    "Finch Koala Lynx Seal Whale Shark Turtle Zebra Cat Dog Parrot Falcon Swan Duck Bee " +
    "Crane Raven Gecko Frog Lizard Crab Fish Moose Squirrel Hedgehog Penguin Sparrow " +
    "Jaguar Lemur Camel Alpaca Crow Kite Puffin Bison Badger Donkey Horse Bunny Mouse " +
    "Kitten Puppy Cheetah Peacock Elephant Pelican Octopus").split(" ");

    static synchronized String get(Context context) {
        AtomicFile file=new AtomicFile(new File(context.getNoBackupFilesDir(),"hshare-name"));
        try {
            String saved=new String(file.readFully(),StandardCharsets.UTF_8);
            if(saved.matches("[A-Za-z]+ [A-Za-z]+"))return saved;
        }
        catch(FileNotFoundException firstUse) {
            // Assign only when the device first opens H Share.
        }
        catch(IOException e) {
            throw new IllegalStateException("Cannot read H Share name",e);
        }
        SecureRandom rng=new SecureRandom();
        String name=WORDS[rng.nextInt(WORDS.length)]+" "+ANIMALS[rng.nextInt(ANIMALS.length)];
        FileOutputStream out=null;
        try {
            out=file.startWrite();
            out.write(name.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
            return name;
        }
        catch(IOException e) {
            if(out!=null)file.failWrite(out);
            throw new IllegalStateException("Cannot save H Share name",e);
        }
    }
}
