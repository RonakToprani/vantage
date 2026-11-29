package com.cinemahome.tv;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Background photos. Your own (files/Pictures) win. Otherwise the daily photo archive of several
 * English-language editions (each edition picks a different image per day: landscapes, wildlife,
 * places) is cached in the app's cache dir with its location caption. The index refreshes daily;
 * images download a few at a time so the first screen never waits on a long download.
 */
public final class Photos {
    public static final class Photo {
        public final File file; public final String caption;
        Photo(File f, String c) { file = f; caption = c; }
    }

    private static final String[] EDITIONS = {"en-US", "en-GB", "en-AU", "en-CA", "en-NZ", "en-IN"};
    private static final int PER_CALL_DOWNLOADS = 6;
    /** captions that mean the daily photo is wildlife rather than a place */
    private static final java.util.regex.Pattern ANIMALS = java.util.regex.Pattern.compile(
        "\\b(fox|foxes|bear|bears|deer|bird|birds|owl|penguin|whale|dolphin|elephant|lion|tiger|panda|monkey|frog|turtle|tortoise|butterfly|seal|otter|wolf|moose|bison|squirrel|cat|dog|puffin|flamingo|jellyfish|eagle|hawk|heron|crane|stork|swan|duck|goose|geese|zebra|giraffe|rhino|hippo|leopard|cheetah|jaguar|lynx|kangaroo|koala|sloth|lemur|gorilla|orangutan|chimpanzee|bee|bees|beetle|spider|snake|lizard|iguana|crocodile|alligator|shark|octopus|crab|starfish|coral|fish|horse|horses|sheep|goat|goats|cow|cows|cattle|pig|reindeer|caribou|elk|antelope|gazelle|wildebeest|meerkat|hedgehog|badger|raccoon|beaver|bat|bats|parrot|macaw|toucan|hummingbird|pelican|albatross|seabird|ibex|chamois|marmot|walrus|manatee|salamander|newt|chameleon|gecko|hyena|cub|cubs|calf|calves|foal|chick|chicks|pup|pups|animal|animals|wildlife|safari|herd|flock|nest|nesting|hatchling|fledgling|fawn|stag|doe|buck|pod|colony|species|endangered|migration|migrating|starling|starlings|murmuration|macaque|macaques|alpaca|alpacas|llama|llamas|koi|hare|rabbit|rabbits|owlet|wombat|platypus|capybara|tapir|okapi|mandrill|baboon|gibbon|ibis|egret|kingfisher|osprey|falcon|vulture|condor|cormorant|gannet|tern|gull|gulls|sandpiper|plover|loon|grebe|wren|robin|finch|sparrow|warbler|magpie|crow|raven|jay|cardinal|oriole|woodpecker|quetzal|peacock|pheasant|grouse|ptarmigan|turkey|emu|ostrich|cassowary|kiwi|lemming|vole|mole|shrew|weasel|stoat|marten|mink|wolverine|skunk|porcupine|armadillo|anteater|pangolin|aardvark|dugong|narwhal|beluga|orca|porpoise|sea lion|sea otter|stingray|ray|rays|eel|eels|salmon|trout|squid|nudibranch|anemone|urchin|lobster|shrimp|snail|slug|caterpillar|moth|dragonfly|damselfly|ladybug|ant|ants|termite|wasp|hornet|mantis|cicada|cricket|grasshopper|locust|scorpion|tarantula|toad|axolotl|cobra|python|viper|adder|rattlesnake|anaconda|boa|monitor|komodo|skink|anole|caiman|gharial|wild boar|warthog|hog|donkey|mule|camel|camels|dromedary|yak|yaks|water buffalo|buffalo|musk ox|oxen|ram|ewe|lamb|lambs|kid|kids|piglet|piglets|kitten|kittens|puppy|puppies|duckling|ducklings|gosling|cygnet|cygnets|joey|poult)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern CAT_ANIMALS = java.util.regex.Pattern.compile("animal|wildlife|bird|fauna|mammal|insect|reptile|amphibian|fish|zoo|cattle|horse|sheep|goat|dog|cat|deer|whale|seal|penguin|primate|rodent", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final String COMMONS = "https://commons.wikimedia.org/w/api.php?action=query&generator=categorymembers&gcmtitle=Category:Featured_pictures_of_landscapes&gcmtype=file&gcmlimit=50&prop=imageinfo|categories&clshow=!hidden&cllimit=40&iiprop=url|extmetadata|size&iiurlwidth=1920&iiextmetadatafilter=ImageDescription|Artist&format=json&gcmstartsortkeyprefix=";

    public static List<Photo> list(Context ctx) {
        List<Photo> out = new ArrayList<>();
        for (File f : Scene.photos(ctx)) out.add(new Photo(f, ""));
        if (!out.isEmpty()) return out;

        File dir = new File(ctx.getCacheDir(), "daily");
        dir.mkdirs();
        File index = new File(dir, "index3.json");
        try {
            if (!index.isFile() || System.currentTimeMillis() - index.lastModified() > 24 * 3600_000L) refreshIndex(dir, index);
        } catch (Exception ignored) { }
        try {
            JSONArray arr = new JSONArray(read(index));
            int downloads = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                File f = new File(dir, o.getString("file"));
                if (!f.isFile() && downloads < PER_CALL_DOWNLOADS) {
                    try { download(o.getString("url"), f); downloads++; } catch (Exception ignored) { }
                }
                if (f.isFile() && f.length() > 10_000) out.add(new Photo(f, o.optString("caption", "")));
            }
        } catch (Exception ignored) { }
        Collections.shuffle(out, new java.util.Random(index.lastModified())); // stable order for a day
        return out;
    }

    private static final Object LOCK = new Object();

    /**
     * The photo for a time slot: the slot-th entry of the day's stable order, fetched on demand.
     * The order covers the whole index (not just what happens to be downloaded), so the overlay and
     * the activity, asking seconds apart, land on the same picture. Falls forward to the next entry
     * only when a download fails.
     */
    public static Photo pick(Context ctx, int slot) {
        synchronized (LOCK) {
            List<File> own = Scene.photos(ctx);
            if (!own.isEmpty()) return new Photo(own.get(Math.floorMod(slot, own.size())), "");
            List<JSONObject> entries = index(ctx);
            if (entries.isEmpty()) return null;
            File dir = new File(ctx.getCacheDir(), "daily");
            int n = entries.size();
            for (int k = 0; k < Math.min(n, 4); k++) {
                try {
                    JSONObject o = entries.get(Math.floorMod(slot + k, n));
                    File f = new File(dir, o.getString("file"));
                    if (!f.isFile()) download(o.getString("url"), f);
                    if (f.isFile() && f.length() > 10_000) return new Photo(f, o.optString("caption", ""));
                } catch (Exception ignored) { }
            }
            return null;
        }
    }

    /** Fetch the next slot's photo ahead of time so the rotation never waits on the network. */
    public static void prefetch(Context ctx, int slot) {
        synchronized (LOCK) {
            if (!Scene.photos(ctx).isEmpty()) return;
            List<JSONObject> entries = index(ctx);
            if (entries.isEmpty()) return;
            try {
                JSONObject o = entries.get(Math.floorMod(slot, entries.size()));
                File f = new File(new File(ctx.getCacheDir(), "daily"), o.getString("file"));
                if (!f.isFile()) download(o.getString("url"), f);
            } catch (Exception ignored) { }
        }
    }

    /** The day's index in its stable shuffled order (refreshed when older than a day). */
    private static List<JSONObject> index(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "daily");
        dir.mkdirs();
        File index = new File(dir, "index3.json");
        try {
            if (!index.isFile() || System.currentTimeMillis() - index.lastModified() > 24 * 3600_000L) refreshIndex(dir, index);
        } catch (Exception ignored) { }
        List<JSONObject> out = new ArrayList<>();
        try { JSONArray arr = new JSONArray(read(index)); for (int i = 0; i < arr.length(); i++) out.add(arr.getJSONObject(i)); }
        catch (Exception ignored) { }
        Collections.shuffle(out, new java.util.Random(index.lastModified()));
        return out;
    }

    private static void refreshIndex(File dir, File index) throws Exception {
        JSONArray saved = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (String mkt : EDITIONS) {
            try {
                JSONArray images = new JSONObject(Data.get("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=" + mkt)).getJSONArray("images");
                for (int i = 0; i < images.length(); i++) {
                    JSONObject img = images.getJSONObject(i);
                    String id = img.optString("hsh", img.optString("startdate", "") + mkt);
                    if (!seen.add(id)) continue;
                    String cap = img.optString("copyright", "");
                    int cut = cap.indexOf(" (©"); if (cut > 0) cap = cap.substring(0, cut);
                    if (ANIMALS.matcher(cap + " " + img.optString("title", "")).find()) continue;   // places only
                    saved.put(new JSONObject().put("file", id + ".jpg").put("url", "https://www.bing.com" + img.getString("url")).put("caption", cap));
                }
            } catch (Exception ignored) { }
        }
        // Wikimedia Commons featured landscapes: editor-selected scenery, freely licensed, place in the caption.
        try {
            String letter = String.valueOf("ABCDEFGHIJKLMNOPRSTUVWY".charAt(new java.util.Random().nextInt(23)));
            JSONObject pages = new JSONObject(Data.get(COMMONS + letter)).getJSONObject("query").getJSONObject("pages");
            java.util.Iterator<String> it = pages.keys(); int added = 0;
            while (it.hasNext() && added < 14) {
                JSONObject pg = pages.getJSONObject(it.next());
                JSONObject ii = pg.getJSONArray("imageinfo").getJSONObject(0);
                double ar = ii.optDouble("thumbwidth", 0) / Math.max(1, ii.optDouble("thumbheight", 1));
                if (ar < 1.35 || ar > 2.2) continue;                      // skip panoramas and portraits
                JSONObject md = ii.optJSONObject("extmetadata");
                String desc = md == null || md.optJSONObject("ImageDescription") == null ? "" : md.getJSONObject("ImageDescription").optString("value", "");
                String artist = md == null || md.optJSONObject("Artist") == null ? "" : md.getJSONObject("Artist").optString("value", "");
                desc = desc.replaceAll("<[^>]+>", "").replaceAll("\\s+", " ").trim();
                artist = artist.replaceAll("<[^>]+>", "").trim();
                if (desc.length() > 70) { int cut = desc.indexOf(". "); desc = cut > 15 && cut < 80 ? desc.substring(0, cut) : desc.substring(0, 70); }
                if (desc.isEmpty()) desc = pg.optString("title", "").replaceFirst("^File:", "").replaceFirst("\\.[a-zA-Z]+$", "").replace('_', ' ');
                StringBuilder cats = new StringBuilder();
                JSONArray cl = pg.optJSONArray("categories");
                if (cl != null) for (int c = 0; c < cl.length(); c++) cats.append(' ').append(cl.getJSONObject(c).optString("title", ""));
                if (ANIMALS.matcher(desc).find() || CAT_ANIMALS.matcher(cats).find()) continue;
                String cap = artist.isEmpty() ? desc : desc + "  ·  photo " + artist;
                saved.put(new JSONObject().put("file", "c" + pg.optString("pageid") + ".jpg").put("url", ii.getString("thumburl")).put("caption", cap));
                added++;
            }
        } catch (Exception ignored) { }
        if (saved.length() == 0) throw new Exception("no images");
        String keep = saved.toString();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) if (f.getName().endsWith(".jpg") && !keep.contains(f.getName())) f.delete();
        try (FileOutputStream fo = new FileOutputStream(index)) { fo.write(keep.getBytes("UTF-8")); }
    }

    private static void download(String url, File to) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000); c.setReadTimeout(20_000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 Vantage/0.4");
        File tmp = new File(to.getPath() + ".part");
        try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) fo.write(b, 0, n);
        } finally { c.disconnect(); }
        if (!tmp.renameTo(to)) tmp.delete();
    }

    private static String read(File f) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return new String(bo.toByteArray(), "UTF-8");
        }
    }

    private Photos() { }
}
