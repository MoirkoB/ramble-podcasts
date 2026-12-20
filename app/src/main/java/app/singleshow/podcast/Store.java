package app.singleshow.podcast;

import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;

public final class Store {
    public static final String STATE_ACTION = "app.singleshow.podcast.STATE";
    public static final int NONE=0, PENDING=1, DOWNLOADED=2, FAILED=3;
    @android.annotation.SuppressLint("StaticFieldLeak") // Stores only the application context.
    private static Store singleton;
    public static synchronized Store get(Context c) {
        if(singleton==null) singleton=new Store(c.getApplicationContext());
        return singleton;
    }
    private final Context app;
    private final SharedPreferences p, playerSettings;
    private final AtomicFile catalog;
    private final File downloads;
    private final File art;
    private final File chapterImports;
    private final Object chapterImportLock = new Object();
    private volatile int chapterImportGeneration;
    static final String CHAPTER_IMPORT_CHANGED = "chapterImportChanged";
    private final DownloadManager dm;
    private final ExecutorService scans=Executors.newSingleThreadExecutor();
    private final Set<String> scheduled = ConcurrentHashMap.newKeySet();
    private final LinkedHashMap<String, Source> sources = new LinkedHashMap<>();
    private final Map<String, Feed> catalogs = new HashMap<>();
    private volatile Map<String,String> episodeOwners = Collections.emptyMap();
    static final class PhonePlaybackOrder {
        final List<String> ids;
        final int statusFilter;
        final boolean downloadedOnly;
        PhonePlaybackOrder(List<String> ids,int statusFilter,boolean downloadedOnly){
            this.ids=ids;this.statusFilter=statusFilter;this.downloadedOnly=downloadedOnly;
        }
    }

    private volatile PhonePlaybackOrder phonePlaybackOrder=new PhonePlaybackOrder(Collections.emptyList(),0,false);
    public volatile Feed feed;
    private volatile Map<String, Feed.Episode> byId = Collections.emptyMap();
    public volatile boolean refreshing, addingSubscription;
    public volatile int restoreGeneration;
    public volatile String error="", subscriptionAddError="";
    static final String SPEED_CHANGED = "podcastSpeedChanged";
    private static final String SUBSCRIPTIONS = "subscriptions:v1";

    private static final class Source {
        final String key, url;
        final boolean legacy;
        boolean active;
        Source(String url, boolean active, boolean legacy) {
            this.key=hash(url);this.url=url;this.active=active;this.legacy=legacy;
        }
    }

    public static final class Subscription {
        public final String key,title,displayName,artwork;
        public final boolean active;
        Subscription(String key,String title,String displayName,String artwork,boolean active){
            this.key=key;this.title=title;this.displayName=displayName;this.artwork=artwork;this.active=active;
        }
    }

    public static final class SavedEpisode {
        public final String id,title,showName,warning;
        public final long bytes;
        SavedEpisode(String id,String title,String showName,long bytes,String warning){
            this.id=id;this.title=title;this.showName=showName;this.bytes=bytes;this.warning=warning;
        }
    }

    private Store(Context app) {
        this.app=app; p=app.getSharedPreferences("library",0);
        playerSettings=app.getSharedPreferences("playback",Context.MODE_PRIVATE);
        catalog=new AtomicFile(new File(app.getFilesDir(),"feed.cache"));
        downloads=new File(app.getExternalFilesDir(null),"episodes");
        art=new File(app.getCacheDir(),"artwork");
        chapterImports=new File(app.getFilesDir(),"chapter-imports");
        dm=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE);
        loadSubscriptions();
        if (playerSettings.contains(PodcastSpeed.LEGACY_KEY)) {
            Map<String,?> previous=playerSettings.getAll();
            SharedPreferences.Editor edit=playerSettings.edit().remove(PodcastSpeed.LEGACY_KEY);
            for (String key : sources.keySet()) {
                String setting=PodcastSpeed.key(key);
                if (!previous.containsKey(setting)) edit.putFloat(setting,PodcastSpeed.restored(previous,key));
            }
            edit.apply();
        }
        for(Source source : sources.values()) {
            try(DataInputStream data=new DataInputStream(catalogFor(source).openRead())) {
                String original=data.readUTF();
                String base=data.readUTF();
                if(original.equals(source.url))catalogs.put(source.key,namespace(source,Feed.parse(data,base)));
            } catch(Exception ignored) {}
        }
        publishSubscriptions();
        for(String key:p.getAll().keySet()){
            if(key.startsWith(TARGET_KEY)){DownloadPlacementJob.schedule(app);break;}
        }
        rescheduleRedirects();
    }

    private void loadSubscriptions() {
        String saved=p.getString(SUBSCRIPTIONS,"");
        if(!saved.isEmpty())try{
            org.json.JSONArray records=new org.json.JSONArray(saved);
            for(int i=0;i<records.length();i++){
                org.json.JSONObject record=records.getJSONObject(i);
                String url=record.getString("url");
                if(!isSafe(url))continue;
                Source source=new Source(url,record.optBoolean("active",true),record.optBoolean("legacy",false));
                sources.put(source.key,source);
            }
            return;
        }catch(org.json.JSONException unreadable){sources.clear();}
        String previous=p.getString("url","");
        if(!previous.isEmpty()){
            Source legacy=new Source(previous,true,true);
            sources.put(legacy.key,legacy);
            saveSubscriptions();
        }
    }

    private void saveSubscriptions(){
        org.json.JSONArray records=new org.json.JSONArray();
        try {
            for(Source source:sources.values()){
                org.json.JSONObject record=new org.json.JSONObject();
                record.put("url",source.url).put("active",source.active).put("legacy",source.legacy);
                records.put(record);
            }
        } catch(org.json.JSONException impossible){throw new AssertionError(impossible);}
        p.edit().putString(SUBSCRIPTIONS,records.toString()).apply();
    }

    private AtomicFile catalogFor(Source source){
        return source.legacy?catalog:new AtomicFile(new File(app.getFilesDir(),"feed-"+source.key+".cache"));
    }

    static String episodeId(String sourceKey,String id,boolean legacy) {
        return legacy?id:"rss:"+hash(sourceKey+":"+id);
    }

    static boolean shouldAutoDownload(boolean baseline,boolean known,boolean enabled,long published,long newest){
        return !baseline&&!known&&enabled&&(published==Long.MIN_VALUE||published>=newest);
    }

    private static Feed namespace(Source source,Feed raw){
        if(source.legacy)return raw;
        List<Feed.Episode> episodes=new ArrayList<>(raw.episodes.size());
        for(Feed.Episode e:raw.episodes)episodes.add(new Feed.Episode(episodeId(source.key,e.id,source.legacy),
                e.title,e.description,e.artwork,e.audio,e.chapters,e.date,e.durationMs,e.lengthBytes,e.embeddedChapters,e.artworkUrls,e.id));
        return new Feed(raw.title,raw.artwork,episodes);
    }

    private synchronized void publishSubscriptions() {
        Map<String, Map<String, String>> archives = EpisodeArchive.bySubscription(p.getAll());
        Map<String, String> owners = new HashMap<>();
        Map<String, Feed.Episode> index = new LinkedHashMap<>();
        Feed single = null;
        int active = 0;
        int loaded = 0;
        for (Source source : sources.values()) {
            Feed raw = catalogs.get(source.key);
            if (source.active) active++;
            if (raw == null) continue;
            Feed withArchives = withDownloads(raw, archives.getOrDefault(source.key, Collections.emptyMap()));
            for (Feed.Episode episode : withArchives.episodes) {
                owners.put(episode.id, source.key);
                if (source.active) index.put(episode.id, episode);
            }
            if (source.active) {
                single = withArchives;
                loaded++;
            }
        }
        episodeOwners = Collections.unmodifiableMap(owners);
        byId = Collections.unmodifiableMap(index);
        if (loaded == 0) {
            feed = null;
        } else if (active == 1) {
            feed = single;
        } else {
            List<Feed.Episode> episodes = new ArrayList<>(index.values());
            sortNewestFirst(episodes);
            feed = new Feed("Ramble", "", episodes);
        }
    }

    static void sortNewestFirst(List<Feed.Episode> episodes) {
        if (episodes.size() < 2) return;
        Map<String, Long> dates = new HashMap<>();
        for (Feed.Episode episode : episodes) dates.computeIfAbsent(episode.date, Store::timestamp);
        // List.sort is stable: episodes with equal or missing dates keep feed order.
        episodes.sort(Comparator.comparingLong((Feed.Episode episode) -> dates.get(episode.date)).reversed());
    }

    private String originalTitle(Source source){
        Feed f=catalogs.get(source.key);
        if(f!=null&&!f.title.trim().isEmpty())return f.title;
        String saved=p.getString("subTitle:"+source.key,"");
        return saved.isEmpty()?"Podcast":saved;
    }

    private String sourceName(Source source){
        String alias=app.getSharedPreferences("show_labels",Context.MODE_PRIVATE).getString(source.key,"");
        return alias==null||alias.trim().isEmpty()?originalTitle(source):alias.trim();
    }

    public synchronized List<Subscription> subscriptions(){
        List<Subscription> answer=new ArrayList<>(sources.size());
        for(Source source:sources.values()){
            Feed f=catalogs.get(source.key);
            answer.add(new Subscription(source.key,originalTitle(source),sourceName(source),f==null?"":f.artwork,source.active));
        }
        return answer;
    }

    public synchronized int activeSubscriptionCount(){
        int count=0;for(Source source:sources.values())if(source.active)count++;
        return count;
    }

    public synchronized String feedUrl(){
        for(Source source:sources.values())if(source.active)return source.url;
        return "";
    }

    public synchronized boolean hasFeed(){return !sources.isEmpty();}

    public String episodeSubscriptionKey(String id){return id==null?"":episodeOwners.getOrDefault(id,"");}

    public float episodeSpeed(String id) {
        String owner=episodeSubscriptionKey(id);
        return owner.isEmpty()?PodcastSpeed.DEFAULT:playerSettings.getFloat(PodcastSpeed.key(owner),PodcastSpeed.DEFAULT);
    }

    public synchronized void setEpisodeSpeed(String id,float rate) {
        String owner=episodeSubscriptionKey(id);
        if(owner.isEmpty()||!PodcastSpeed.valid(rate))return;
        if(episodeSpeed(id)==rate)return;
        playerSettings.edit().putFloat(PodcastSpeed.key(owner),rate).apply();
        app.sendBroadcast(new Intent(STATE_ACTION).setPackage(app.getPackageName()).putExtra(SPEED_CHANGED,true));
    }

    synchronized String activeShowArtwork(String key) {
        Source source=sources.get(key);
        Feed f=catalogs.get(key);
        return source!=null&&source.active&&f!=null?f.artwork:"";
    }

    public synchronized String episodeShowName(String id){
        Source source=sources.get(episodeSubscriptionKey(id));return source==null?"":sourceName(source);
    }

    public synchronized String showName(Feed snapshot){
        Source match=null;
        for(Source source:sources.values())if(source.active){
            if(match!=null)return "Ramble";
            match=source;
        }
        return match==null?"Ramble":sourceName(match);
    }

    public synchronized void setShowName(String value){
        for(Source source:sources.values())if(source.active){renameSubscription(source.key,value);return;}
    }

    public synchronized void renameSubscription(String key,String value){
        Source source=sources.get(key);
        if(source==null)return;
        String alias=value.trim();
        SharedPreferences.Editor edit=app.getSharedPreferences("show_labels",Context.MODE_PRIVATE).edit();
        if(alias.isEmpty()||alias.equals(originalTitle(source)))edit.remove(key);
        else edit.putString(key,alias);
        edit.apply();
        changed(true);
    }

    public void setSubscriptionActive(String key,boolean active){
        synchronized(this){
            Source source=sources.get(key);
            if(source==null||source.active==active)return;
            source.active=active;
            saveSubscriptions();
            publishSubscriptions();
        }
        ScanJob.configure(app);
        changed(true);
        if(active)refresh();
    }

    public synchronized byte[] exportBackup() throws IOException {
        SharedPreferences aliases=app.getSharedPreferences("show_labels",Context.MODE_PRIVATE);
        List<BackupCodec.FeedRecord> records=new ArrayList<>(sources.size());
        for(Source source:sources.values()){
            records.add(new BackupCodec.FeedRecord(source.url,originalTitle(source),
                    aliases.getString(source.key,""),source.active,source.legacy));
        }
        SharedPreferences list=app.getSharedPreferences("episode_list",Context.MODE_PRIVATE);
        return BackupCodec.write(new BackupCodec.Document(records,BackupCodec.filter(p.getAll(),"library"),
                BackupCodec.filter(list.getAll(),"list"),BackupCodec.filter(playerSettings.getAll(),"player")));
    }

    public int restoreBackup(InputStream input) throws IOException {
        BackupCodec.Document backup=BackupCodec.read(input);
        // Validate the entire candidate before changing any preferences or files.
        for(BackupCodec.FeedRecord record:backup.feeds){
            if(!isSafe(record.url))throw new IOException("The backup has an unsupported feed link.");
        }
        synchronized(this){
            String legacyKey="";
            for(Source existing:sources.values())if(existing.legacy)legacyKey=existing.key;
            for(BackupCodec.FeedRecord record:backup.feeds){
                Source old=sources.get(hash(record.url));
                if(old!=null&&old.legacy!=record.legacy)
                    throw new IOException("This backup uses an older ID for a feed already on this device.");
                if(record.legacy&&!legacyKey.isEmpty()&&!legacyKey.equals(hash(record.url)))
                    throw new IOException("This backup conflicts with an older subscription already on this device.");
            }
            SharedPreferences.Editor main=p.edit();
            SharedPreferences.Editor labels=app.getSharedPreferences("show_labels",Context.MODE_PRIVATE).edit();
            for(BackupCodec.FeedRecord record:backup.feeds){
                String key=hash(record.url);
                Source existing=sources.get(key);
                if(existing==null){
                    existing=new Source(record.url,record.active,record.legacy);
                    sources.put(existing.key,existing);
                }else existing.active=record.active;
                if(record.legacy)main.putString("url",record.url);
                if(!record.title.isEmpty())main.putString("subTitle:"+key,record.title);
                if(record.alias.isEmpty())labels.remove(key);else labels.putString(key,record.alias);
            }
            // Missing setting entries represent the app defaults; keep unrelated device-local records.
            for(String flag:BackupCodec.FLAGS)main.remove(flag);
            BackupCodec.apply(main,backup.library);
            main.apply();
            labels.apply();
            SharedPreferences.Editor list=app.getSharedPreferences("episode_list",Context.MODE_PRIVATE).edit();
            for(String key:Arrays.asList("status_filter","downloaded_only","sort","ascending"))list.remove(key);
            BackupCodec.apply(list,backup.list);list.apply();
            SharedPreferences.Editor player=playerSettings.edit();
            for(BackupCodec.FeedRecord record:backup.feeds){
                String key=hash(record.url);
                player.putFloat(PodcastSpeed.key(key),PodcastSpeed.restored(backup.player,key));
            }
            player.apply();
            saveSubscriptions();
            publishSubscriptions();
            restoreGeneration++;
        }
        ScanJob.configure(app);
        changed(true);
        refresh();
        return backup.feeds.size();
    }

    public synchronized byte[] exportOpml() throws IOException {
        List<OpmlCodec.Entry> records=new ArrayList<>(sources.size());
        for(Source source:sources.values())records.add(new OpmlCodec.Entry(source.url,sourceName(source)));
        return OpmlCodec.write(records);
    }

    public int importOpml(InputStream input) throws IOException {
        List<OpmlCodec.Entry> entries=OpmlCodec.read(input);
        int added=0;
        synchronized(this){
            SharedPreferences.Editor edit=p.edit();
            for(OpmlCodec.Entry entry:entries){
                String url=entry.url.trim();
                if(url.regionMatches(true,0,"http://",0,7)&&!isSafe(url))url="https://"+url.substring(7);
                if(url.length()>8192||!isSafe(url))continue;
                Source candidate=new Source(url,false,false);
                if(sources.containsKey(candidate.key))continue;
                sources.put(candidate.key,candidate);
                edit.putString("subTitle:"+candidate.key,BackupCodec.clean(entry.title,220));
                added++;
            }
            if(added>0){
                edit.apply();
                saveSubscriptions();
                publishSubscriptions();
            }
        }
        if(added>0)changed(true);
        return added;
    }

    public Feed.Episode find(String id){return id==null?null:byId.get(id);}
    public boolean autoScan(){return p.getBoolean("scan",true);}
    public boolean autoDownload(){return p.getBoolean("autoDownload",false);}
    public boolean wifiOnly(){return p.getBoolean("wifi",true);}
    public boolean autoPlayNext(){return p.getBoolean("autoPlayNext",false);}
    public void setAutoPlayNext(boolean enabled){p.edit().putBoolean("autoPlayNext",enabled).apply();changed(true);}
    public boolean downloadOnPlay(){return p.getBoolean("downloadOnPlay",false);}
    public void setDownloadOnPlay(boolean enabled){p.edit().putBoolean("downloadOnPlay",enabled).apply();changed(false);}
    void publishPhonePlaybackOrder(PhonePlaybackOrder order){phonePlaybackOrder=order;}
    PhonePlaybackOrder phonePlaybackOrder(){return phonePlaybackOrder;}
    public boolean autoDelete(){return p.getBoolean("autoDelete",false);}
    public void setAutoScan(boolean b){p.edit().putBoolean("scan",b).apply();ScanJob.configure(app);changed(false);}
    public void setAutoDownload(boolean b){p.edit().putBoolean("autoDownload",b).apply();if(b)refresh();changed(false);}
    public void setWifiOnly(boolean b){p.edit().putBoolean("wifi",b).apply();rescheduleRedirects();changed(false);}
    public void setAutoDelete(boolean b){p.edit().putBoolean("autoDelete",b).apply();changed(false);}
    public boolean episodeArtworkColors(){return p.getBoolean("episodeArtworkColors",false);}
    public void setEpisodeArtworkColors(boolean enabled){p.edit().putBoolean("episodeArtworkColors",enabled).apply();changed(false);}
    public boolean openPlayerOnLaunch(){return p.getBoolean("openPlayerOnLaunch",false);}
    public void setOpenPlayerOnLaunch(boolean enabled){p.edit().putBoolean("openPlayerOnLaunch",enabled).apply();changed(false);}
    boolean miniPlayerDismissed(String id){return id.equals(p.getString("dismissedMiniEpisode",""));}
    void dismissMiniPlayer(String id){p.edit().putString("dismissedMiniEpisode",id).apply();changed(false);}
    void clearMiniPlayerDismissal(){
        if(p.contains("dismissedMiniEpisode")){p.edit().remove("dismissedMiniEpisode").apply();changed(false);}
    }
    public boolean swapUnfoldedPlayer(){return p.getBoolean("swapUnfoldedPlayer",false);}
    public void setSwapUnfoldedPlayer(boolean enabled){p.edit().putBoolean("swapUnfoldedPlayer",enabled).apply();changed(false);}

    public void refresh(){refresh(null);}
    public void refresh(Runnable done){
        List<String> active=new ArrayList<>();
        synchronized(this){
            for(Source source:sources.values())if(source.active&&scheduled.add(source.key))active.add(source.key);
        }
        if(active.isEmpty()){
            if(done!=null)scans.execute(done);
            return;
        }
        scans.execute(()->{
            refreshing=true;error="";changed(false);
            try {
                for(String key:active){
                    Source source;
                    synchronized(this){source=sources.get(key);if(source!=null&&!source.active)source=null;}
                    if(source==null)continue;
                    try{loadSource(source,false);}
                    catch(Exception failure){error=feedError(failure);}
                }
            }finally{
                scheduled.removeAll(active);
                refreshing=false;changed(false);if(done!=null)done.run();
            }
        });
    }

    /** Legacy debug fixture entry point; adding never removes the existing subscription. */
    public void replace(String url){addSubscription(url);}

    public synchronized void addSubscription(String url){
        if(addingSubscription)return;
        String value=url.trim();
        if(value.length()>8192||!isSafe(value)){
            subscriptionAddError="Enter a valid HTTPS podcast feed URL.";changed(false);return;
        }
        Source source=new Source(value,true,false);
        if(sources.containsKey(source.key)){
            subscriptionAddError="That podcast is already in your subscriptions.";changed(false);return;
        }
        addingSubscription=true;subscriptionAddError="";changed(false);
        scans.execute(()->{
            try{loadSource(source,true);}
            catch(Exception failure){subscriptionAddError=feedError(failure);}
            finally{addingSubscription=false;changed(false);}
        });
    }

    private static String feedError(Exception failure){
        if(failure instanceof HttpFailure){
            int status=((HttpFailure)failure).status;
            return status==401||status==403?"The feed or subscription link was refused. Check the URL.":
                    "The feed server returned HTTP "+status+".";
        }
        return failure instanceof IOException?"Couldn’t load the feed. Check the URL and connection.":
                "This link didn’t return a readable podcast feed.";
    }

    private void loadSource(Source source,boolean adding) throws Exception {
        Response response=fetch(source.url,24*1024*1024,"application/rss+xml, application/atom+xml, application/xml, text/xml");
        Feed fetched=namespace(source,Feed.parse(new ByteArrayInputStream(response.bytes),response.url));
        synchronized(this){
            if(!adding&&!source.active)return; // The owner may have switched it off during the request.
            String seenKey=source.legacy?"seen":"seen:"+source.key;
            String newestKey=source.legacy?"newest":"newest:"+source.key;
            boolean baseline=adding||!p.contains(seenKey);
            Set<String> known=baseline?new LinkedHashSet<>():new LinkedHashSet<>(p.getStringSet(seenKey,Collections.emptySet()));
            long priorNewest=baseline?Long.MIN_VALUE:p.getLong(newestKey,Long.MIN_VALUE);
            long newest=priorNewest;
            AtomicFile cache=catalogFor(source);
            FileOutputStream out=cache.startWrite();
            try{
                DataOutputStream d=new DataOutputStream(out);
                d.writeUTF(source.url);d.writeUTF(response.url);d.write(response.bytes);d.flush();
                cache.finishWrite(out);
            }catch(Exception failure){cache.failWrite(out);throw failure;}
            if(adding){sources.put(source.key,source);saveSubscriptions();}
            catalogs.put(source.key,fetched);
            publishSubscriptions();
            for(Feed.Episode episode:fetched.episodes){
                long published=timestamp(episode.date);
                if(shouldAutoDownload(baseline,known.contains(episode.id),autoDownload(),published,priorNewest))download(episode);
                known.add(episode.id);newest=Math.max(newest,published);
            }
            if(known.size()>Math.max(5000,fetched.episodes.size()+200)){
                known=new LinkedHashSet<>();
                for(Feed.Episode episode:fetched.episodes)known.add(episode.id);
            }
            p.edit().putStringSet(seenKey,known).putLong(newestKey,newest).apply();
        }
        ScanJob.configure(app);
        changed(true);
    }
    static long timestamp(String value) {
        try{return java.time.Instant.parse(value).toEpochMilli();}catch(Exception ignored){}
        try{return java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli();}catch(Exception ignored){}
        try{return java.time.ZonedDateTime.parse(value,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();}catch(Exception ignored){}
        for(String fmt:new String[]{"EEE, dd MMM yyyy HH:mm:ss Z","dd MMM yyyy HH:mm:ss Z"}) {
            try{
                java.text.SimpleDateFormat f=new java.text.SimpleDateFormat(fmt,Locale.US);f.setLenient(false);
                Date d=f.parse(value);if(d!=null)return d.getTime();
            }catch(Exception ignored){}
        }
        return Long.MIN_VALUE;
    }
    private static final String SYNC_OWN="sync-own:", SYNC_SEEN="sync-seen:";
    private String syncProtectedId;
    private final Map<String,Long> syncedRevisions=new HashMap<>();
    private long syncedRevision;

    synchronized void protectSyncPosition(String id) { syncProtectedId=id; }
    synchronized long remoteProgressRevision(String id) { return syncedRevisions.getOrDefault(id,0L); }

    private String syncKey(Feed.Episode episode) {
        String owner=episodeSubscriptionKey(episode.id);
        return owner.isEmpty()?"":hash(owner+":"+episode.originalId);
    }

    private static String syncEntry(ProgressSyncState.Entry entry) {
        return entry.device+":"+entry.time+":"+entry.position+":"+entry.duration+":"+(entry.played?"1":"0");
    }

    private static ProgressSyncState.Entry parseSyncEntry(Object value) {
        if(!(value instanceof String))return null;
        String[] parts=((String)value).split(":");
        if(parts.length!=5||!ProgressSyncState.validDevice(parts[0]))return null;
        try {
            return new ProgressSyncState.Entry(parts[0],Long.parseLong(parts[1]),Long.parseLong(parts[2]),
                    Long.parseLong(parts[3]),"1".equals(parts[4]));
        } catch(NumberFormatException ignored) {return null;}
    }

    synchronized Map<String,ProgressSyncState.Entry> ownSyncProgress(String device) {
        Map<String,?> prefs=p.getAll();
        Map<String,ProgressSyncState.Entry> records=new HashMap<>();
        for(Map.Entry<String,?> item:prefs.entrySet()){
            if(!item.getKey().startsWith(SYNC_OWN))continue;
            ProgressSyncState.Entry entry=parseSyncEntry(item.getValue());
            if(entry!=null&&device.equals(entry.device))records.put(item.getKey().substring(SYNC_OWN.length()),entry);
        }
        for(Feed.Episode episode:byId.values()){
            String key=syncKey(episode);
            if(key.isEmpty()||records.containsKey(key)||prefs.containsKey(SYNC_SEEN+key)
                    ||episode.id.equals(syncProtectedId))continue;
            long time=position(episode.id);
            boolean played=listened(episode.id);
            if(time>0||played)records.put(key,new ProgressSyncState.Entry(device,0,
                    Math.min(Integer.MAX_VALUE,time),Math.min(Integer.MAX_VALUE,duration(episode.id)),played));
        }
        return ProgressSyncState.bounded(records);
    }

    synchronized boolean recordLocalSyncProgress(String id,String device) {
        Feed.Episode episode=byId.get(id);
        if(episode==null)return false;
        String key=syncKey(episode);
        if(key.isEmpty())return false;
        long pos=Math.min(Integer.MAX_VALUE,position(id)),dur=Math.min(Integer.MAX_VALUE,duration(id));
        boolean played=listened(id);
        ProgressSyncState.Entry latest=parseSyncEntry(p.getString(SYNC_SEEN+key,null));
        if(latest!=null&&latest.sameProgress(pos,dur,played))return false;
        long now=System.currentTimeMillis();
        long time=latest==null?now:Math.max(now,Math.min(now+3_600_000L,latest.time+1));
        ProgressSyncState.Entry entry=new ProgressSyncState.Entry(device,time,pos,dur,played);
        String value=syncEntry(entry);
        p.edit().putString(SYNC_OWN+key,value).putString(SYNC_SEEN+key,value).apply();
        return true;
    }

    synchronized void mergeSyncProgress(Map<String,ProgressSyncState.Entry> entries,String device) {
        SharedPreferences.Editor edit=p.edit();
        boolean updated=false,seen=false;
        for(Feed.Episode episode:byId.values()){
            if(episode.id.equals(syncProtectedId))continue;
            String key=syncKey(episode);
            ProgressSyncState.Entry incoming=entries.get(key);
            if(incoming==null)continue;
            ProgressSyncState.Entry latest=parseSyncEntry(p.getString(SYNC_SEEN+key,null));
            if(!incoming.newerThan(latest))continue;
            edit.putString(SYNC_SEEN+key,syncEntry(incoming));seen=true;
            if(device.equals(incoming.device))continue;
            edit.putLong("pos:"+episode.id,incoming.position)
                    .putBoolean("played:"+episode.id,incoming.played);
            if(incoming.duration>0)edit.putLong("duration:"+episode.id,incoming.duration);
            syncedRevisions.put(episode.id,++syncedRevision);
            updated=true;
        }
        if(seen)edit.apply();
        if(updated)changed(true);
    }

    public long position(String id){return p.getLong("pos:"+id,0);}
    public long duration(String id){return p.getLong("duration:"+id,0);}
    public boolean listened(String id){return p.getBoolean("played:"+id,false);}
    public String lastId(){return p.getString("last","");}
    public synchronized void saveProgress(String id,long time,long duration,boolean completed) {
        if(id==null||id.isEmpty())return;
        SharedPreferences.Editor ed=p.edit().putString("last",id).putLong("pos:"+id,Math.max(0,time));
        if(duration>0)ed.putLong("duration:"+id,duration);
        if(completed)ed.putBoolean("played:"+id,true);
        ed.apply();
        if(completed && autoDelete()) removeDownload(id); else changed(false);
    }
    public synchronized void setListened(String id,boolean yes){
        SharedPreferences.Editor ed=p.edit().putBoolean("played:"+id,yes);
        if (!yes) ed.remove("pos:"+id);
        ed.apply();
        ListeningSync.get(app).record(this,id);
        changed(true);
    }
    private static final String APP_FOLDER = "App storage";
    private static final String FOLDER_KEY = "downloadFolder";
    private static final String LABEL_KEY = "downloadFolderLabel";
    private static final String FILE_KEY = "document:";
    private static final String SIZE_KEY = "documentSize:";
    private static final String TREE_KEY = "documentTree:";
    private static final String TARGET_KEY = "downloadTarget:";
    private static final String CANDIDATE_KEY = "downloadPartial:";
    private static final String REDIRECT_KEY = "downloadRedirect:";
    private static final String REDIRECTED_KEY = "downloadRedirected:";
    private static final String WARNING_KEY = "downloadWarning:";
    private static final String FALLBACK_WARNING = "Saved in app storage instead. The selected folder couldn’t be written to.";
    private static final String ACCESS_WARNING = "Download folder access was lost. Select the same folder again to restore access.";
    private final ExecutorService documentDeletes = Executors.newSingleThreadExecutor();
    private final Set<String> deletingDocuments = ConcurrentHashMap.newKeySet();

    public String downloadFolderLabel() { return p.getString(LABEL_KEY, APP_FOLDER); }
    public String downloadWarning(String id) {
        String tree = p.getString(TREE_KEY + id, "");
        if (!tree.isEmpty() && !treePermissions(tree, false)) return ACCESS_WARNING;
        return p.getString(WARNING_KEY + id, "");
    }

    public String downloadIssue(String id) {
        String warning = downloadWarning(id);
        if (!warning.isEmpty()) return warning;
        long row = p.getLong("download:" + id, -1);
        return redirectFailed(row) && p.getLong(REDIRECT_KEY + id, -2) != row
                ? "The audio link redirected too many times. Tap to retry." : "";
    }

    public synchronized void setDownloadFolder(Uri tree, int grantFlags) throws IOException {
        if (tree == null) {
            boolean saved = p.edit().remove(FOLDER_KEY).remove(LABEL_KEY).commit();
            if (!saved) throw new IOException("Couldn’t save the download folder.");
            changed(false);
            return;
        }
        if (!"content".equals(tree.getScheme()) || !DocumentsContract.isTreeUri(tree))
            throw new IOException("Choose a folder from Android’s file picker.");
        final int needed = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        ContentResolver resolver = app.getContentResolver();
        try {
            PersistedFolderGrant.select(needed, grantFlags, () -> persistedTreeAccess(resolver, tree),
                    flags -> resolver.takePersistableUriPermission(tree, flags),
                    flags -> resolver.releasePersistableUriPermission(tree, flags),
                    () -> saveDownloadFolder(resolver, tree));
        } catch (IllegalArgumentException | SecurityException e) {
            throw new IOException("Android couldn’t retain access to that folder.");
        }
        changed(true);
    }

    private void saveDownloadFolder(ContentResolver resolver, Uri tree) throws IOException {
        Uri folder = rootDocument(tree);
        String label;
        try (Cursor cursor = resolver.query(folder, new String[]{Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS}, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst() || !Document.MIME_TYPE_DIR.equals(cursor.getString(1))
                    || (cursor.getInt(2) & Document.FLAG_DIR_SUPPORTS_CREATE) == 0) {
                throw new IOException("Android can’t save files in that folder.");
            }
            label = cursor.isNull(0) ? "" : cursor.getString(0).trim();
        }
        String previousFolder = p.getString(FOLDER_KEY, null);
        String previousLabel = p.getString(LABEL_KEY, null);
        boolean saved = p.edit().putString(FOLDER_KEY, tree.toString())
                .putString(LABEL_KEY, label.isEmpty() ? "Chosen folder" : label).commit();
        if (!saved) {
            // A failed commit can still have changed SharedPreferences in memory.
            p.edit().putString(FOLDER_KEY, previousFolder).putString(LABEL_KEY, previousLabel).apply();
            throw new IOException("Couldn’t save the download folder.");
        }
    }

    private static int persistedTreeAccess(ContentResolver resolver, Uri tree) {
        int access = 0;
        for (UriPermission grant : resolver.getPersistedUriPermissions()) {
            if (!tree.equals(grant.getUri())) continue;
            if (grant.isReadPermission()) access |= Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if (grant.isWritePermission()) access |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        }
        return access;
    }

    private Set<String> readableTrees() {
        Set<String> permitted = new HashSet<>();
        try {
            for (UriPermission grant : app.getContentResolver().getPersistedUriPermissions()) {
                if (grant.isReadPermission()) permitted.add(grant.getUri().toString());
            }
        } catch (RuntimeException ignored) {}
        return permitted;
    }

    private boolean treePermissions(String uri, boolean requireWrite) {
        try {
            for (UriPermission grant : app.getContentResolver().getPersistedUriPermissions()) {
                if (grant.getUri().toString().equals(uri) && grant.isReadPermission()
                        && (!requireWrite || grant.isWritePermission())) return true;
            }
        } catch (RuntimeException ignored) {}
        return false;
    }

    private static Uri rootDocument(Uri tree) {
        return DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
    }

    private int managerStatus(long row) {
        if (row < 0) return 0;
        try (Cursor cursor = dm.query(new DownloadManager.Query().setFilterById(row))) {
            return cursor != null && cursor.moveToFirst()
                    ? cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private boolean redirectFailed(long row) {
        if (row < 0) return false;
        try (Cursor cursor = dm.query(new DownloadManager.Query().setFilterById(row))) {
            return cursor != null && cursor.moveToFirst()
                    && cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_FAILED
                    && cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)) == DownloadManager.ERROR_TOO_MANY_REDIRECTS;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public int downloadState(String id) {
        String document = p.getString(FILE_KEY + id, "");
        if (!document.isEmpty()) return treePermissions(p.getString(TREE_KEY + id, ""), false)
                ? DOWNLOADED : FAILED;
        String target = p.getString(TARGET_KEY + id, "");
        long row = p.getLong("download:" + id, -1);
        if (row >= 0 && p.getLong(REDIRECT_KEY + id, -2) == row) return PENDING;
        int status = managerStatus(row);
        if (!target.isEmpty() && status == DownloadManager.STATUS_SUCCESSFUL) {
            DownloadPlacementJob.schedule(app);
        }
        return localState(id, status, target);
    }

    private int localState(String id, int status, String target) {
        if (status == DownloadManager.STATUS_FAILED) return FAILED;
        if (status != 0 && status != DownloadManager.STATUS_SUCCESSFUL) return PENDING;
        if (!target.isEmpty() && status == DownloadManager.STATUS_SUCCESSFUL) return PENDING;
        return hasLocalDownload(id) ? DOWNLOADED : NONE;
    }

    public Map<String,Integer> downloadStates() {
        Map<String, ?> prefs = p.getAll();
        HashMap<Long,String> ids=new HashMap<>();
        HashMap<String,Integer> result=new HashMap<>();
        Set<String> readable = null;
        for (Map.Entry<String,?> entry : prefs.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("download:") && entry.getValue() instanceof Long) {
                ids.put((Long)entry.getValue(),key.substring(9));
            } else if (key.startsWith(FILE_KEY) && entry.getValue() instanceof String) {
                if (readable == null) readable = readableTrees();
                String episode = key.substring(FILE_KEY.length());
                result.put(episode, readable.contains(prefs.get(TREE_KEY + episode)) ? DOWNLOADED : FAILED);
            }
        }
        if (ids.isEmpty()) return result;
        boolean placementReady = false;
        try(Cursor c=dm.query(new DownloadManager.Query())){
            if(c!=null) {
                int id=c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
                int statusColumn=c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS);
                while(c.moveToNext()) {
                    String episode=ids.remove(c.getLong(id));
                    if(episode==null || result.containsKey(episode)) continue;
                    int status=c.getInt(statusColumn);
                    if (Long.valueOf(c.getLong(id)).equals(prefs.get(REDIRECT_KEY + episode))) {
                        result.put(episode, PENDING);
                        continue;
                    }
                    String target = (String) prefs.get(TARGET_KEY + episode);
                    if (target == null) target = "";
                    if (status == DownloadManager.STATUS_SUCCESSFUL && !target.isEmpty()) placementReady = true;
                    int resolved = localState(episode, status, target);
                    if (resolved != NONE) result.put(episode, resolved);
                }
            }
        }catch(RuntimeException ignored){}
        for (String id : ids.values()) {
            if (!result.containsKey(id) && hasLocalDownload(id)) result.put(id, DOWNLOADED);
        }
        if (placementReady) DownloadPlacementJob.schedule(app);
        return result;
    }

    public long localBytes(String id) {
        if (p.contains(FILE_KEY + id)) return p.getLong(SIZE_KEY + id, -1);
        File file = downloadFile(id);
        return file.isFile() ? file.length() : -1;
    }
    public boolean downloaded(String id){return downloadState(id)==DOWNLOADED;}
    public long downloadBytes(String id){return downloaded(id)?localBytes(id):-1;}
    private File downloadFile(String id){ return new File(downloads,hash(id)+".audio"); }
    private boolean hasLocalDownload(String id) {
        File file = downloadFile(id);
        return file.isFile() && file.length() > 0;
    }
    private Uri availableDownload(String id) {
        // Snapshot these values together so a completed stage is not removed before its URI is read.
        synchronized (this) {
            String document = p.getString(FILE_KEY + id, "");
            if (!document.isEmpty() && treePermissions(p.getString(TREE_KEY + id, ""), false)) {
                return Uri.parse(document);
            }
            long row = p.getLong("download:" + id, -1);
            if (!p.contains(TARGET_KEY + id) && hasLocalDownload(id)
                    && (row < 0 || managerStatus(row) == DownloadManager.STATUS_SUCCESSFUL)) {
                return Uri.fromFile(downloadFile(id));
            }
            return null;
        }
    }
    public Uri audioUri(Feed.Episode episode){
        Uri local = availableDownload(episode.id);
        return local != null ? local : isSafe(episode.audio)?Uri.parse(episode.audio):Uri.EMPTY;
    }
    public synchronized boolean download(Feed.Episode ep) {
        // A previously managed document whose grant was revoked must not be overwritten by retry.
        if (p.contains(FILE_KEY + ep.id)) return downloaded(ep.id);
        int state=downloadState(ep.id);
        if(state==PENDING||state==DOWNLOADED)return true;
        if(!isSafe(ep.audio))return false;
        long older=p.getLong("download:"+ep.id,-1);
        String target = p.getString(FOLDER_KEY, "");
        if (redirectFailed(older)) return queueRedirect(ep.id, older);
        return enqueueDownload(ep, ep.audio, target, older, false);
    }

    // Call while holding the store lock. Network probing happens outside this lock.
    private boolean enqueueDownload(Feed.Episode ep, String audio, String target, long older, boolean redirected) {
        try {
            if (older >= 0) dm.remove(older);
            File file = downloadFile(ep.id);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(audio));
            boolean wifi = wifiOnly();
            req.setTitle(ep.title).setDescription(app.getString(R.string.app_name))
                .setDestinationInExternalFilesDir(app,null,"episodes/"+file.getName())
                .setAllowedOverMetered(!wifi)
                .setAllowedNetworkTypes(wifi ? DownloadManager.Request.NETWORK_WIFI :
                       DownloadManager.Request.NETWORK_WIFI | DownloadManager.Request.NETWORK_MOBILE)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            if (redirected) req.addRequestHeader("User-Agent", "Ramble/" + BuildConfig.VERSION_NAME + " Android");
            long rid = dm.enqueue(req);
            SharedPreferences.Editor edit = p.edit().putLong("download:"+ep.id,rid)
                    .remove(WARNING_KEY + ep.id).remove(REDIRECT_KEY + ep.id);
            if (redirected) edit.putLong(REDIRECTED_KEY + ep.id, rid); else edit.remove(REDIRECTED_KEY + ep.id);
            if (target.isEmpty()) edit.remove(TARGET_KEY + ep.id); else edit.putString(TARGET_KEY + ep.id, target);
            if (!edit.commit()) {
                dm.remove(rid);
                return false;
            }
            archive(ep);
            if (!target.isEmpty() && managerStatus(rid) == DownloadManager.STATUS_SUCCESSFUL) {
                DownloadPlacementJob.schedule(app);
            }
            changed(true);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private synchronized boolean queueRedirect(String id, long row) {
        if (p.getLong("download:" + id, -1) != row) return false;
        if (!p.edit().putLong(REDIRECT_KEY + id, row).remove(WARNING_KEY + id).commit()) return false;
        if (!DownloadRedirectJob.schedule(app, wifiOnly())) {
            p.edit().remove(REDIRECT_KEY + id).apply();
            return false;
        }
        changed(true);
        return true;
    }

    synchronized void rescheduleRedirects() {
        for (String key : p.getAll().keySet()) if (key.startsWith(REDIRECT_KEY)) {
            DownloadRedirectJob.schedule(app, wifiOnly());
            return;
        }
    }

    boolean finishRedirects(BooleanSupplier active) {
        for (Map.Entry<String, ?> item : p.getAll().entrySet()) {
            if (!active.getAsBoolean()) return true;
            if (!item.getKey().startsWith(REDIRECT_KEY) || !(item.getValue() instanceof Long)) continue;
            String id = item.getKey().substring(REDIRECT_KEY.length());
            long row = (Long) item.getValue();
            Feed.Episode episode = find(id);
            String checkpoint = null;
            boolean wifi = wifiOnly();
            if (wifi) {
                android.net.ConnectivityManager conn = app.getSystemService(android.net.ConnectivityManager.class);
                if (conn == null || conn.isActiveNetworkMetered()) return true;
            }
            if (episode != null && redirectFailed(row)) {
                try {
                    checkpoint = DownloadRedirects.advance(episode.audio, "Ramble/" + BuildConfig.VERSION_NAME + " Android",
                            Store::isSafe, () -> active.getAsBoolean() && wifi == wifiOnly()
                                    && p.getLong(REDIRECT_KEY + id, -2) == row);
                } catch (IOException ignored) { /* Keep the original error available for retry. */ }
            }
            synchronized (this) {
                if (!active.getAsBoolean() || wifi != wifiOnly()) return true;
                if (p.getLong(REDIRECT_KEY + id, -2) != row || p.getLong("download:" + id, -1) != row) continue;
                if (checkpoint != null && !checkpoint.equals(episode.audio)
                        && enqueueDownload(episode, checkpoint, p.getString(TARGET_KEY + id, ""), row, true)) continue;
                p.edit().remove(REDIRECT_KEY + id).putString(WARNING_KEY + id,
                        "Couldn’t follow the audio link. Tap to retry.").apply();
                changed(true);
            }
        }
        return false;
    }

    public synchronized void removeDownload(String id) {
        String document = p.getString(FILE_KEY + id, "");
        if (!document.isEmpty()) {
            if (!deletingDocuments.add(id)) return;
            documentDeletes.execute(() -> {
                boolean removed = deleteDocument(document);
                synchronized (Store.this) {
                    deletingDocuments.remove(id);
                    if (!document.equals(p.getString(FILE_KEY + id, ""))) return;
                    if (removed) {
                        removeDownloadRecords(id);
                    } else {
                        p.edit().putString(WARNING_KEY + id,
                                "Couldn’t remove the file from the selected folder. Check its permissions.").apply();
                        changed(true);
                    }
                }
            });
            return;
        }
        String partial = p.getString(CANDIDATE_KEY + id, "");
        removeDownloadRecords(id);
        if (!partial.isEmpty()) documentDeletes.execute(() -> deleteDocument(partial));
    }

    private void removeDownloadRecords(String id) {
        long rid=p.getLong("download:"+id,-1);
        if(rid>=0)try{dm.remove(rid);}catch(RuntimeException ignored){}
        File file=downloadFile(id);if(file.isFile())file.delete();
        String owner=episodeSubscriptionKey(id);
        if(owner.isEmpty())for(String key:p.getAll().keySet()){
            if(key.startsWith("archive:")&&key.endsWith(":"+id)){
                owner=key.substring(8,key.length()-id.length()-1);
                break;
            }
        }
        p.edit().remove("download:"+id).remove("archive:"+owner+":"+id)
                .remove(REDIRECT_KEY + id).remove(REDIRECTED_KEY + id)
                .remove(TARGET_KEY + id).remove(CANDIDATE_KEY + id).remove(WARNING_KEY + id)
                .remove(FILE_KEY + id).remove(TREE_KEY + id).remove(SIZE_KEY + id).apply();
        publishSubscriptions();
        changed(true);
    }

    private boolean deleteDocument(String raw) {
        if (raw.isEmpty()) return true;
        try {
            return DocumentsContract.deleteDocument(app.getContentResolver(), Uri.parse(raw));
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }
    private void archive(Feed.Episode episode) {
        String owner = episodeSubscriptionKey(episode.id);
        if (!owner.isEmpty()) {
            p.edit().putString("archive:" + owner + ":" + episode.id, EpisodeArchive.encode(episode)).apply();
        }
    }

    public List<SavedEpisode> savedEpisodes(){
        Map<String,Integer> states=downloadStates();
        if(states.isEmpty())return Collections.emptyList();
        Map<String,SavedEpisode> saved=new LinkedHashMap<>();
        Map<String,?> prefs=p.getAll();
        for(Map.Entry<String,?> entry:prefs.entrySet()){
            String key=entry.getKey();
            if(!key.startsWith("archive:")||key.length()<=73||!(entry.getValue() instanceof String))continue;
            int separator=key.indexOf(':',8);
            if(separator<0)continue;
            String sub=key.substring(8,separator),id=key.substring(separator+1);
            if(states.getOrDefault(id,NONE)!=DOWNLOADED || saved.containsKey(id))continue;
            try{
                org.json.JSONObject data=new org.json.JSONObject((String)entry.getValue());
                String show;
                synchronized(this){
                    Source source=sources.get(sub);
                    show=source==null?"Podcast":sourceName(source);
                }
                saved.put(id,new SavedEpisode(id,data.optString("title","Saved episode"),show,localBytes(id),downloadWarning(id)));
            }catch(org.json.JSONException ignored){}
        }
        for(Map.Entry<String,Integer> entry:states.entrySet()){
            String id=entry.getKey();
            if(entry.getValue()!=DOWNLOADED||saved.containsKey(id))continue;
            Feed.Episode episode=find(id);
            saved.put(id,new SavedEpisode(id,episode==null?"Saved episode":episode.title,episodeShowName(id),localBytes(id),downloadWarning(id)));
        }
        List<SavedEpisode> result=new ArrayList<>(saved.values());
        result.sort(Comparator.comparing((SavedEpisode entry)->entry.showName,String.CASE_INSENSITIVE_ORDER)
                .thenComparing(entry->entry.title,String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private Feed withDownloads(Feed feed, Map<String, String> archives) {
        if (archives.isEmpty()) return feed;
        Set<String> existing = new HashSet<>();
        for (Feed.Episode episode : feed.episodes) existing.add(episode.id);

        List<Feed.Episode> retained = new ArrayList<>();
        for (Map.Entry<String, String> entry : archives.entrySet()) {
            String id = entry.getKey();
            if (existing.contains(id) || (!hasLocalDownload(id) && !p.contains(FILE_KEY + id))) continue;
            try {
                retained.add(EpisodeArchive.decode(id, entry.getValue()));
            } catch (org.json.JSONException ignored) {
                // A damaged record must not hide the rest of the feed.
            }
        }
        if (retained.isEmpty()) return feed;
        sortNewestFirst(retained);
        List<Feed.Episode> episodes = new ArrayList<>(feed.episodes);
        episodes.addAll(retained);
        return new Feed(feed.title, feed.artwork, episodes);
    }

    public void downloadChanged(long id){
        if(id<0)return;
        for(Map.Entry<String,?> entry:p.getAll().entrySet()) {
            if(entry.getKey().startsWith("download:") && Long.valueOf(id).equals(entry.getValue())){
                String episode = entry.getKey().substring(9);
                if (p.getLong(REDIRECTED_KEY + episode, -1) != id && redirectFailed(id)) queueRedirect(episode, id);
                if (p.contains(TARGET_KEY + episode) && managerStatus(id) == DownloadManager.STATUS_SUCCESSFUL) {
                    DownloadPlacementJob.schedule(app);
                }
                publishSubscriptions();
                changed(true);return;
            }
        }
    }
    void reschedulePlacementIfReady() {
        for (Map.Entry<String, ?> item : p.getAll().entrySet()) {
            if (!item.getKey().startsWith(TARGET_KEY) || !(item.getValue() instanceof String)) continue;
            String id = item.getKey().substring(TARGET_KEY.length());
            if (managerStatus(p.getLong("download:" + id, -1)) == DownloadManager.STATUS_SUCCESSFUL) {
                DownloadPlacementJob.schedule(app);
                return;
            }
        }
    }

    void finishPlacements(BooleanSupplier active) {
        for (Map.Entry<String, ?> item : p.getAll().entrySet()) {
            if (!active.getAsBoolean()) return;
            if (!item.getKey().startsWith(TARGET_KEY) || !(item.getValue() instanceof String)) continue;
            String id = item.getKey().substring(TARGET_KEY.length());
            long row = p.getLong("download:" + id, -1);
            int status = managerStatus(row);
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                placeDownload(id, row, (String) item.getValue(), active);
            } else if (row < 0 || status == DownloadManager.STATUS_FAILED && !redirectFailed(row)) {
                synchronized (this) {
                    if (matchesPlacement(id, row, (String) item.getValue())) {
                        p.edit().remove(TARGET_KEY + id).apply();
                    }
                }
            }
        }
    }

    private synchronized boolean matchesPlacement(String id, long row, String tree) {
        return row == p.getLong("download:" + id, -1)
                && tree.equals(p.getString(TARGET_KEY + id, ""));
    }

    private void placeDownload(String id, long row, String treeRaw, BooleanSupplier active) {
        String candidate = "";
        boolean published = false;
        try {
            if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
            if (!treePermissions(treeRaw, true)) throw new IOException("Folder permission expired");
            String previous = p.getString(CANDIDATE_KEY + id, "");
            String mime = "";
            try {
                String supplied = dm.getMimeTypeForDownloadedFile(row);
                if (supplied != null) mime = supplied.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
            } catch (RuntimeException ignored) {}
            Feed.Episode episode = find(id);
            if (episode == null) episode = archivedForPlacement(id);
            AudioName target = AudioName.forEpisode(episode, mime, id);
            File stage = downloadFile(id);
            long expectedBytes = stage.length();
            if (expectedBytes <= 0) throw new IOException("Downloaded audio unavailable");
            Uri output;
            synchronized (this) {
                if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
            }
            if (!previous.isEmpty()) deleteDocument(previous);
            output = DocumentsContract.createDocument(app.getContentResolver(), rootDocument(Uri.parse(treeRaw)),
                    target.mime, target.title);
            if (output == null) throw new IOException("Couldn’t create episode file");
            candidate = output.toString();
            synchronized (this) {
                if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
                if (!p.edit().putString(CANDIDATE_KEY + id, candidate).commit())
                    throw new IOException("Couldn’t save the download state");
            }
            BooleanSupplier stillWanted = () -> active.getAsBoolean() && matchesPlacement(id, row, treeRaw);
            if (!stillWanted.getAsBoolean()) return;
            String actual;
            try (InputStream from = new FileInputStream(stage);
                 OutputStream into = app.getContentResolver().openOutputStream(output, "w")) {
                if (into == null) throw new IOException("Couldn’t write episode file");
                actual = TransferCheck.digest(from, into, expectedBytes, stillWanted);
            }
            try (InputStream verify = app.getContentResolver().openInputStream(output)) {
                if (verify == null || !actual.equals(TransferCheck.digest(verify, null, expectedBytes, stillWanted))) {
                    throw new IOException("Copied audio did not match");
                }
            }
            synchronized (this) {
                if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
                if (!p.edit().putString(FILE_KEY + id, candidate).putString(TREE_KEY + id, treeRaw)
                        .putLong(SIZE_KEY + id, expectedBytes).remove(TARGET_KEY + id)
                        .remove(CANDIDATE_KEY + id).remove(WARNING_KEY + id).remove("download:" + id).commit()) {
                    // SharedPreferences can update memory before reporting a failed disk write.
                    // Restore the staging record before falling back so its usable audio is not lost.
                    p.edit().remove(FILE_KEY + id).remove(TREE_KEY + id).remove(SIZE_KEY + id)
                         .putLong("download:" + id,row).putString(TARGET_KEY + id,treeRaw)
                         .putString(CANDIDATE_KEY + id,candidate).apply();
                    throw new IOException("Couldn’t save download location");
                }
                published = true;
                // DownloadManager removes only its original staging file, never the chosen document.
                try { dm.remove(row); } catch (RuntimeException ignored) {}
                if (stage.isFile()) stage.delete();
            }
        } catch (Exception failed) {
            synchronized (this) {
                if (active.getAsBoolean() && matchesPlacement(id, row, treeRaw)) {
                    p.edit().remove(TARGET_KEY + id).putString(WARNING_KEY + id, FALLBACK_WARNING).apply();
                }
            }
        } finally {
            if (!published && !candidate.isEmpty()) {
                boolean cleaned = deleteDocument(candidate);
                synchronized (this) {
                    if (cleaned && candidate.equals(p.getString(CANDIDATE_KEY + id, ""))) {
                        p.edit().remove(CANDIDATE_KEY + id).apply();
                    }
                }
            }
            publishSubscriptions();
            changed(true);
        }
    }

    private Feed.Episode archivedForPlacement(String id) {
        // A download can finish after the active feed changed; preserve its original title when possible.
        String suffix = ":" + id;
        for (Map.Entry<String, ?> entry : p.getAll().entrySet()) {
            if (!entry.getKey().startsWith("archive:") || !entry.getKey().endsWith(suffix)
                    || !(entry.getValue() instanceof String)) continue;
            try {
                org.json.JSONObject j = new org.json.JSONObject((String) entry.getValue());
                return new Feed.Episode(id,j.getString("title"),"", "",j.optString("audio"),"", "",
                        -1,-1,Collections.emptyList());
            } catch (org.json.JSONException ignored) {}
        }
        return null;
    }
    private final Map<String,Long> artFailures=new ConcurrentHashMap<>();
    private final Object[] artLocks=new Object[12];
    { for(int i=0;i<artLocks.length;i++)artLocks[i]=new Object(); }
    public File artworkFile(Feed.Episode ep){
        for(String url:ep.artworkUrls){File f=artFile(url);if(f!=null)return f;}
        Feed f=feed;
        if(f!=null&&!ep.artworkUrls.contains(f.artwork))return artFile(f.artwork);
        return null;
    }
    public File artFile(String url){
        if(url.isEmpty())return null;
        String fetchUrl=url;
        if(!isSafe(fetchUrl)&&fetchUrl.regionMatches(true,0,"http://",0,7))
            fetchUrl="https://"+fetchUrl.substring(7);
        if(!isSafe(fetchUrl))return null;
        String id=hash(fetchUrl);
        long now=android.os.SystemClock.elapsedRealtime();
        synchronized(artLocks[(id.hashCode()&Integer.MAX_VALUE)%artLocks.length]){
            File result=new File(art,id+".jpg");
            if(result.isFile()){result.setLastModified(System.currentTimeMillis());return result;}
            Long failed=artFailures.get(id);
            if(failed!=null && now-failed<35_000)return null;
            if(artFailures.size()>128)artFailures.entrySet().removeIf(entry->now-entry.getValue()>=35_000);
            if(artFailures.size()>256)artFailures.clear();
            File file=loadArtwork(fetchUrl,result);
            if(file==null)artFailures.put(id,now);
            else artFailures.remove(id);
            return file;
        }
    }
    /** Fetch a sharper copy only while the user is viewing the artwork. */
    Bitmap openArtworkPreview(String url) {
        try {
            if (!isSafe(url) && url.regionMatches(true,0,"http://",0,7))
                url="https://"+url.substring(7);
            if (!isSafe(url)) return null;
            Response response=fetch(url,12*1024*1024,"image/*");
            BitmapFactory.Options bounds=new BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(response.bytes,0,response.bytes.length,bounds);
            int sample=ArtworkPreviewSize.sample(bounds.outWidth,bounds.outHeight);
            if(sample==0) return null;
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inSampleSize=sample;
            return BitmapFactory.decodeByteArray(response.bytes,0,response.bytes.length,options);
        } catch(Exception ignored) {
            return null;
        }
    }

    private File loadArtwork(String url,File result){
        try{
            Response resp=fetch(url,12*1024*1024,"image/*");
            BitmapFactory.Options size=new BitmapFactory.Options();size.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(resp.bytes,0,resp.bytes.length,size);
            if(size.outWidth<1||size.outHeight<1||(long)size.outWidth*size.outHeight>96_000_000L)return null;
            BitmapFactory.Options options=new BitmapFactory.Options();
            while(Math.max(size.outWidth,size.outHeight)/Math.max(1,options.inSampleSize)>720)
                options.inSampleSize=Math.max(2,options.inSampleSize*2);
            Bitmap bitmap=BitmapFactory.decodeByteArray(resp.bytes,0,resp.bytes.length,options);
            if(bitmap==null)return null;
            art.mkdirs();
            File tmp=File.createTempFile("img-",".tmp",art);
            try{
                try(FileOutputStream output=new FileOutputStream(tmp)){
                    if(!bitmap.compress(Bitmap.CompressFormat.JPEG,89,output))return null;
                }
                if(!tmp.renameTo(result) && !result.isFile())return null;
                pruneArt();
                return result;
            }finally{bitmap.recycle();tmp.delete();}
        }catch(Exception ignored){return null;}
    }
    private synchronized void pruneArt() {
        File[] images=art.listFiles((dir,name)->name.endsWith(".jpg"));
        if(images==null||images.length<=240)return;
        Arrays.sort(images,Comparator.comparingLong(File::lastModified));
        for(int i=0;i<images.length-220;i++)images[i].delete();
    }
    int chapterImportGeneration() { return chapterImportGeneration; }

    private AtomicFile chapterFile(String id) {
        return new AtomicFile(new File(chapterImports, hash(id) + ".json"));
    }

    List<Feed.Chapter> importedChapters(String id) throws IOException {
        synchronized (chapterImportLock) {
            AtomicFile file = chapterFile(id);
            if (!file.getBaseFile().exists() && !new File(file.getBaseFile().getPath() + ".bak").exists())
                return null;
            try (InputStream input = file.openRead()) {
                return Feed.parseChapterImport(input).chapters;
            }
        }
    }

    void importCommentChapters(String episodeId, String json) throws IOException {
        importChapters(episodeId, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    void importChapters(String id, InputStream input) throws IOException {
        Feed.ImportedChapters parsed = Feed.parseChapterImport(input);
        synchronized (chapterImportLock) {
            if (find(id) == null) throw new IOException("This episode is no longer available.");
            if (!chapterImports.isDirectory() && !chapterImports.mkdirs())
                throw new IOException("Couldn’t save the imported chapters.");
            AtomicFile file = chapterFile(id);
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                out.write(parsed.bytes);
                file.finishWrite(out);
            } catch (IOException e) {
                file.failWrite(out);
                throw new IOException("Couldn’t save the imported chapters.", e);
            }
            // AtomicFile's commit methods can log errors without throwing.
            if (!Arrays.equals(file.readFully(), parsed.bytes))
                throw new IOException("Couldn’t save the imported chapters.");
            announceChapterImportChange();
        }
    }

    void removeChapterImport(String id) throws IOException {
        synchronized (chapterImportLock) {
            AtomicFile file = chapterFile(id);
            file.delete();
            if (file.getBaseFile().exists() || new File(file.getBaseFile().getPath() + ".bak").exists())
                throw new IOException("Couldn’t remove the imported chapters.");
            announceChapterImportChange();
        }
    }

    private void announceChapterImportChange() {
        chapterImportGeneration++;
        app.sendBroadcast(new Intent(STATE_ACTION).setPackage(app.getPackageName())
                .putExtra(CHAPTER_IMPORT_CHANGED, true));
    }

    public List<Feed.Chapter> chapters(Feed.Episode ep) throws Exception {
        if(ep.chapters.isEmpty())return ep.embeddedChapters.isEmpty()?embeddedAudioChapters(ep):ep.embeddedChapters;
        try{
            Response r=fetch(ep.chapters,2*1024*1024,"application/json, application/xml, text/xml");
            List<Feed.Chapter> external=Feed.parseChapters(new ByteArrayInputStream(r.bytes),r.type,r.url);
            return external.isEmpty()?ep.embeddedChapters:external;
        }catch(Exception e){if(!ep.embeddedChapters.isEmpty())return ep.embeddedChapters;throw e;}
    }
    private List<Feed.Chapter> embeddedAudioChapters(Feed.Episode ep) {
        try {
            Uri downloaded = availableDownload(ep.id);
            if (downloaded != null) {
                try (InputStream raw = app.getContentResolver().openInputStream(downloaded)) {
                    if (raw != null) return Id3Chapters.parse(new BufferedInputStream(raw));
                }
            }
            URL url=new URL(ep.audio);
            for(int i=0;i<5;i++){
                if(!isSafe(url.toString()))return Collections.emptyList();
                HttpURLConnection conn=(HttpURLConnection)url.openConnection();
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(7_000);conn.setReadTimeout(7_000);
                conn.setRequestProperty("User-Agent","Ramble/"+BuildConfig.VERSION_NAME+" Android");
                conn.setRequestProperty("Range","bytes=0-2097161");
                try{
                    int code=conn.getResponseCode();
                    if((code==301||code==302||code==303||code==307||code==308)&&conn.getHeaderField("Location")!=null){
                        url=new URL(url,conn.getHeaderField("Location"));continue;
                    }
                    if(code!=200&&code!=206)return Collections.emptyList();
                    try(InputStream input=new BufferedInputStream(conn.getInputStream())){
                        return Id3Chapters.parse(input);
                    }
                }finally{conn.disconnect();}
            }
        }catch(Exception ignored){}
        return Collections.emptyList();
    }
    private void changed(boolean catalogChanged){
        app.sendBroadcast(new Intent(STATE_ACTION).setPackage(app.getPackageName()).putExtra("catalog",catalogChanged));
    }
    private static String hash(String input){
        try{
            byte[] d=MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb=new StringBuilder(64);
            for(byte b:d){sb.append(Character.forDigit((b>>4)&15,16));sb.append(Character.forDigit(b&15,16));}
            return sb.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static boolean isSafe(String raw) {
        try{
            URI u=new URI(raw);
            return u.getHost()!=null && u.getRawUserInfo()==null &&
                ("https".equalsIgnoreCase(u.getScheme()) || BuildConfig.DEBUG && "http".equalsIgnoreCase(u.getScheme())
                      && (u.getHost().equals("127.0.0.1")||u.getHost().equals("10.0.2.2")));
        }catch(Exception ignored){return false;}
    }
    private static Response fetch(String requested,int limit,String accept) throws Exception {
        URL url=new URL(requested);
        long deadline=android.os.SystemClock.elapsedRealtime()+55_000;
        for(int redirects=0;redirects<6;redirects++){
            if(!isSafe(url.toString()))throw new IOException("TLS required");
            HttpURLConnection conn=(HttpURLConnection)url.openConnection();
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(12_000);conn.setReadTimeout(15_000);
            conn.setRequestProperty("User-Agent","Ramble/"+BuildConfig.VERSION_NAME+" Android");conn.setRequestProperty("Accept",accept);
            try{
                int code=conn.getResponseCode();
                if((code==301||code==302||code==303||code==307||code==308)&&conn.getHeaderField("Location")!=null){
                    url=new URL(url,conn.getHeaderField("Location"));continue;
                }
                if(code<200||code>=300)throw new HttpFailure(code);
                try(InputStream raw=conn.getInputStream();InputStream in="gzip".equalsIgnoreCase(conn.getContentEncoding())?new GZIPInputStream(raw):raw;
                    ByteArrayOutputStream data=new ByteArrayOutputStream()) {
                    byte[] b=new byte[16*1024];int n;int count=0;
                    while((n=in.read(b))!=-1) {
                        count+=n;if(count>limit||android.os.SystemClock.elapsedRealtime()>deadline)throw new IOException("Response limit");
                        data.write(b,0,n);
                    }
                    return new Response(data.toByteArray(),url.toString(),conn.getContentType());
                }
            }finally{conn.disconnect();}
        }
        throw new IOException("Redirect limit");
    }
    private static final class Response{
        final byte[] bytes;final String url,type;
        Response(byte[] bytes,String url,String type){this.bytes=bytes;this.url=url;this.type=type==null?"":type;}
    }
    private static final class HttpFailure extends IOException {
        final int status;HttpFailure(int status){this.status=status;}
    }
}
