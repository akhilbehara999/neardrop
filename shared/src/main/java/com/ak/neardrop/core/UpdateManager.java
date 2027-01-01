package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

/** Explicit or opt-in startup release checks. No telemetry, installer execution or automatic download. Only exact public repository
 * release assets with an API-provided SHA-256 digest are eligible. Preview releases
 * are labeled explicitly. HTTPS/platform trust + repository digest verifies integrity,
 * not an independent publisher signature. Android/Windows enforce installer signing.
 * Reference: https://docs.github.com/en/rest/releases/releases
 */
public final class UpdateManager {
    private static final String API="https://api.github.com/repos/akhilbehara999/neardrop/releases?per_page=20";
    private static final String DOWNLOAD="https://github.com/akhilbehara999/neardrop/releases/download/";
    private static final int MAX_JSON=2*1024*1024,BUFFER=128*1024;
    private static final long MAX_ASSET=512L*1024*1024;
    public static final class Release{
        public final String version,assetName,sha256;
        public final URL downloadUrl;
        public final boolean isNewer,prerelease;
        public final long sizeBytes;
        private Release(String version,String name,String sha,long size,URL url,boolean newer,boolean preview){
            this.version=version;assetName=name;sha256=sha;sizeBytes=size;downloadUrl=url;isNewer=newer;prerelease=preview;
        }
    }
    private UpdateManager(){}
    /** assetName is a suffix such as universal.apk, arm64-v8a.apk or Windows-x64.zip;
     * a current full NearDrop-x.y.z-asset name is also accepted. Only SemVer numeric
     * tags vX.Y.Z are eligible (preview status comes from the release's flag).
     */
    public static Release check(String installedVersion,String assetName)throws IOException{
        return check(installedVersion,assetName,false);
    }
    public static Release checkStable(String installedVersion,String assetName)throws IOException{
        return check(installedVersion,assetName,true);
    }
    private static Release check(String installedVersion,String assetName,boolean stableOnly)throws IOException{
        String installed=normalizeVersion(installedVersion);
        String suffix=normalizeSuffix(assetName);
        HttpsURLConnection conn=open(new URL(API));
        conn.setRequestProperty("Accept","application/vnd.github+json");
        conn.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
        try{
            if(conn.getResponseCode()!=200)throw new IOException("GitHub update check unavailable (HTTP "+conn.getResponseCode()+")");
            long size=conn.getContentLengthLong();if(size>MAX_JSON)throw new IOException("Release metadata is too large");
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            long deadline=System.nanoTime()+30_000_000_000L;
            try(InputStream in=conn.getInputStream()){
                byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))!=-1){
                    if(output.size()+n>MAX_JSON||System.nanoTime()>deadline)throw new IOException("Release metadata limit exceeded");
                    output.write(buf,0,n);
                }
            }
            String json;
            try{json=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString();}
            catch(CharacterCodingException e){throw new IOException("Malformed release metadata",e);}
            return parseReleases(json,installed,suffix,stableOnly);
        }finally{conn.disconnect();}
    }
    static Release parseReleases(String json,String installedVersion,String assetName)throws IOException{
        return parseReleases(json,installedVersion,assetName,false);
    }
    static Release parseReleases(String json,String installedVersion,String assetName,boolean stableOnly)throws IOException{
        String installed=normalizeVersion(installedVersion),suffix=normalizeSuffix(assetName);
        if(json==null||json.length()>MAX_JSON)throw new IOException("Invalid release metadata length");
        Object parsed=new Json(json).parse();
        if(!(parsed instanceof List))throw new IOException("Release metadata not an array");
        Release result=null;
        for(Object value:(List<?>)parsed){
            if(!(value instanceof Map))continue;Map<?,?> release=(Map<?,?>)value;
            if(stableOnly&&!Boolean.FALSE.equals(release.get("prerelease")))continue;
            Object tagValue=release.get("tag_name");
            if(!(tagValue instanceof String)||!Boolean.FALSE.equals(release.get("draft"))||
                    !(release.get("prerelease") instanceof Boolean))continue;
            String tag=(String)tagValue;
            if(!tag.matches("v(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})"))continue;
            String version=normalizeVersion(tag);
            if(result!=null&&compare(version,result.version)<=0)continue;
            Object assets=release.get("assets");if(!(assets instanceof List))continue;
            String expected="NearDrop-"+version+"-"+suffix;
            Map<?,?> found=null;
            for(Object item:(List<?>)assets){
                if(!(item instanceof Map))continue;Map<?,?> a=(Map<?,?>)item;
                if(!expected.equals(a.get("name")))continue;
                if(found!=null)throw new IOException("Duplicate update asset name");
                found=a;
            }
            if(found==null)continue;
            Object digest=found.get("digest"),state=found.get("state"),url=found.get("browser_download_url"),size=found.get("size");
            if(!"uploaded".equals(state)||!(digest instanceof String)||!((String)digest).matches("sha256:[0-9a-fA-F]{64}")||
                    !(size instanceof Long)||(Long)size<=0||(Long)size>MAX_ASSET||!(url instanceof String)||
                    !(DOWNLOAD+tag+"/"+expected).equals(url))
                throw new IOException("Update asset has missing digest, unsafe URL, or invalid size");
            result=new Release(version,expected,((String)digest).substring(7).toLowerCase(Locale.ROOT),(Long)size,
                    new URL((String)url),compare(version,installed)>0,Boolean.TRUE.equals(release.get("prerelease")));
        }
        if(result==null)throw new IOException("No compatible published release with SHA-256 metadata was found");
        return result;
    }
    private static String normalizeVersion(String in){
        String version=in==null?"":in;
        if(version.startsWith("v"))version=version.substring(1);
        if(!version.matches("(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})"))
            throw new IllegalArgumentException("Expected a version like 0.4.0");
        return version;
    }
    private static String normalizeSuffix(String in){
        String suffix=in==null?"":in.replaceFirst("^NearDrop-[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}-","");
        if(!suffix.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}\\.(apk|zip|exe|msi|msix)"))
            throw new IllegalArgumentException("Invalid update asset name");
        return suffix;
    }
    private static int compare(String a,String b){
        String[] x=a.split("\\."),y=b.split("\\.");
        for(int i=0;i<3;i++){int c=Integer.compare(Integer.parseInt(x[i]),Integer.parseInt(y[i]));if(c!=0)return c;}return 0;
    }
    private static HttpsURLConnection open(URL url)throws IOException{
        if(!"https".equals(url.getProtocol())||url.getUserInfo()!=null||(url.getPort()!=-1&&url.getPort()!=443))
            throw new IOException("Only HTTPS release requests are allowed");
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent","NearDrop-Explicit-Update-Check");
        return c;
    }
    private static boolean allowedAssetHost(URL url){
        String host=url.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(url.getProtocol())&&url.getUserInfo()==null&&(url.getPort()==-1||url.getPort()==443)&&
            ("github.com".equals(host)||"release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host));
    }
    /** Explicit action only; does not install or open the result. Verify full
     * payload size/digest before exposing it to installer UI; no overwrite.
     */
    public static File downloadVerified(Release release,File privateDir,AtomicBoolean cancelled)throws IOException{
        Objects.requireNonNull(release);
        if(!release.isNewer)throw new IOException("No newer release to download");
        if(!allowedAssetHost(release.downloadUrl))throw new IOException("Invalid download host");
        Path dir=PrivateState.secureDirectory(privateDir),target=dir.resolve(release.assetName);
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)){
            if(verifyDownloaded(target.toFile(),release))return target.toFile();
            throw new IOException("A different file already exists at the update download location");
        }
        Path tmp=Files.createTempFile(dir,".nd-update-",".part");PrivateState.restrictFile(tmp);
        HttpsURLConnection connection=null;
        try{
            URL url=release.downloadUrl;
            for(int hops=0;hops<=5;hops++){
                if(!allowedAssetHost(url))throw new IOException("Unsafe download redirect");
                if(cancelled(cancelled))throw new InterruptedIOException("Download cancelled");
                connection=open(url);int response=connection.getResponseCode();
                if(response>=300&&response<400){
                    String location=connection.getHeaderField("Location");connection.disconnect();connection=null;
                    if(location==null||hops==5)throw new IOException("Too many download redirects");
                    url=new URL(url,location);continue;
                }
                if(response!=200)throw new IOException("Download unavailable (HTTP "+response+")");
                break;
            }
            if(connection==null)throw new IOException("Download unavailable");
            long announced=connection.getContentLengthLong();
            if(announced>=0&&announced!=release.sizeBytes)throw new IOException("Download size differs from release metadata");
            MessageDigest md=TransferEngine.digest();long total=0;
            try(InputStream in=connection.getInputStream(); FileOutputStream out=new FileOutputStream(tmp.toFile())){
                byte[] buf=new byte[BUFFER];int n;
                while((n=in.read(buf))!=-1){
                    if(cancelled(cancelled))throw new InterruptedIOException("Download cancelled");
                    if(total+n>release.sizeBytes)throw new IOException("Download exceeds expected size");
                    out.write(buf,0,n);md.update(buf,0,n);total+=n;
                }
                out.getFD().sync();
            }
            if(total!=release.sizeBytes||!MessageDigest.isEqual(md.digest(),TransferEngine.unhex(release.sha256)))
                throw new IOException("Downloaded update failed SHA-256 verification");
            if(cancelled(cancelled))throw new InterruptedIOException("Download cancelled");
            // Default Files.move fails if target exists. File is already fully verified.
            Files.move(tmp,target);
            return target.toFile();
        }finally{if(connection!=null)connection.disconnect();Files.deleteIfExists(tmp);}
    }
    private static boolean cancelled(AtomicBoolean flag){return Thread.currentThread().isInterrupted()||flag!=null&&flag.get();}
    public static boolean verifyDownloaded(File file,Release release)throws IOException{
        if(file==null||release==null)return false;
        Path path=file.toPath();
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)!=release.sizeBytes)return false;
        try(InputStream in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){return verifyDownloaded(in,release);}
    }
    /** Reads but does not close caller-owned streams. Useful with Android SAF. */
    public static boolean verifyDownloaded(InputStream in,Release release)throws IOException{
        if(in==null||release==null)return false;
        MessageDigest md=TransferEngine.digest();
        long total=0;byte[] b=new byte[BUFFER];int n;
        while((n=in.read(b))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Verification cancelled");
            if(total+n>release.sizeBytes)return false;
            total+=n;md.update(b,0,n);
        }
        return total==release.sizeBytes&&MessageDigest.isEqual(md.digest(),TransferEngine.unhex(release.sha256));
    }
    /** A bounded JSON reader to avoid adding a network/update library to the offline app. */
    private static final class Json{
        final String src;int pos,tokens;
        Json(String src){this.src=src;}
        IOException error(){return new IOException("Malformed release metadata");}
        void ws(){while(pos<src.length()&&" \r\n\t".indexOf(src.charAt(pos))>=0)pos++;}
        boolean eat(char x){ws();if(pos<src.length()&&src.charAt(pos)==x){pos++;return true;}return false;}
        Object parse()throws IOException{Object value=read(0);ws();if(pos!=src.length())throw error();return value;}
        Object read(int depth)throws IOException{
            if(depth>32||++tokens>50000)throw error();ws();if(pos>=src.length())throw error();
            char c=src.charAt(pos);
            if(c=='{'){
                pos++;Map<String,Object> map=new LinkedHashMap<>();if(eat('}'))return map;
                do{ws();String key=string();if(map.containsKey(key)||!eat(':'))throw error();map.put(key,read(depth+1));}while(eat(','));
                if(!eat('}'))throw error();return map;
            }
            if(c=='['){
                pos++;List<Object> list=new ArrayList<>();if(eat(']'))return list;
                do{list.add(read(depth+1));}while(eat(','));
                if(!eat(']'))throw error();return list;
            }
            if(c=='"')return string();
            if(src.startsWith("true",pos)){pos+=4;return Boolean.TRUE;}
            if(src.startsWith("false",pos)){pos+=5;return Boolean.FALSE;}
            if(src.startsWith("null",pos)){pos+=4;return null;}
            int start=pos;
            if(c=='-')pos++;
            if(pos>=src.length())throw error();
            if(src.charAt(pos)=='0')pos++;
            else{
                if(src.charAt(pos)<'1'||src.charAt(pos)>'9')throw error();
                while(pos<src.length()&&src.charAt(pos)>='0'&&src.charAt(pos)<='9')pos++;
            }
            boolean integer=true;
            if(pos<src.length()&&src.charAt(pos)=='.'){
                integer=false;pos++;int from=pos;while(pos<src.length()&&src.charAt(pos)>='0'&&src.charAt(pos)<='9')pos++;
                if(from==pos)throw error();
            }
            if(pos<src.length()&&(src.charAt(pos)=='e'||src.charAt(pos)=='E')){
                integer=false;pos++;if(pos<src.length()&&(src.charAt(pos)=='+'||src.charAt(pos)=='-'))pos++;
                int from=pos;while(pos<src.length()&&src.charAt(pos)>='0'&&src.charAt(pos)<='9')pos++;if(from==pos)throw error();
            }
            if(pos-start>64)throw error();
            if(!integer)return src.substring(start,pos); // not eligible for integral asset size
            try{return Long.valueOf(src.substring(start,pos));}catch(NumberFormatException e){throw error();}
        }
        String string()throws IOException{
            if(!eat('"'))throw error();StringBuilder b=new StringBuilder();
            while(pos<src.length()){
                char c=src.charAt(pos++);
                if(c=='"')return b.toString();
                if(c<32)throw error();
                if(c=='\\'){
                    if(pos>=src.length())throw error();c=src.charAt(pos++);
                    switch(c){
                        case '"':case '/':case '\\':break;
                        case 'b':c='\b';break;case 'f':c='\f';break;case 'n':c='\n';break;case 'r':c='\r';break;case 't':c='\t';break;
                        case 'u':
                            if(pos+4>src.length())throw error();int code=0;
                            for(int i=0;i<4;i++){int n=Character.digit(src.charAt(pos++),16);if(n<0)throw error();code=(code<<4)|n;}
                            c=(char)code;break;
                        default:throw error();
                    }
                }
                if(b.length()>=65536)throw error();b.append(c);
            }
            throw error();
        }
    }
}
