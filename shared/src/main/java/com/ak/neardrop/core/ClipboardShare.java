package com.ak.neardrop.core;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.SecureRandom;

/** Explicitly staged plain UTF-8 text. No background clipboard access, URL launch,
 * automatic paste or OS clipboard mutation. Receiver must approve normal file transfer
 * then separately choose preview/copy. Filename is only a UI hint, not authentication.
 */
public final class ClipboardShare {
    public static final int MAX_BYTES=64*1024;
    private ClipboardShare(){}
    public static boolean isClipboardFile(String name){
        return name!=null&&name.matches("NearDrop-clipboard-[a-f0-9]{32}\\.txt");
    }
    public static File stage(File privateStageDir,String text)throws IOException{
        if(text==null||text.isEmpty()||text.length()>MAX_BYTES)throw new IOException("Clipboard text must be 1–64 KiB");
        ByteBuffer data;
        try{data=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text));}
        catch(CharacterCodingException e){throw new IOException("Clipboard text is not valid Unicode",e);}
        if(data.remaining()>MAX_BYTES)throw new IOException("Clipboard text exceeds 64 KiB");
        byte[] payload=new byte[data.remaining()];data.get(payload);
        Path dir=PrivateState.secureDirectory(privateStageDir);
        byte[] random=new byte[16];new SecureRandom().nextBytes(random);
        Path file=dir.resolve("NearDrop-clipboard-"+TransferEngine.hex(random)+".txt");
        // Atomic unique file creation, since raw clipboard may contain private data.
        boolean created=false;
        try(OutputStream out=Files.newOutputStream(file,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
            created=true;PrivateState.restrictFile(file);out.write(payload);
        }catch(IOException e){if(created)Files.deleteIfExists(file);throw e;}
        return file.toFile();
    }
    /** Strict UTF-8 bounded read. Always call only for deliberate preview/copy.
     * Do not interpret text as HTML, Markdown, executable command or filename.
     */
    public static String read(File file)throws IOException{
        if(file==null||!isClipboardFile(file.getName()))throw new IOException("Not a NearDrop clipboard file");
        Path path=file.toPath();
        PrivateState.requireRegular(path,MAX_BYTES);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(InputStream in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1){if(out.size()+n>MAX_BYTES)throw new IOException("Clipboard text exceeds 64 KiB");out.write(buf,0,n);}
        }
        try{return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString();}
        catch(CharacterCodingException e){throw new IOException("Invalid clipboard UTF-8",e);}
    }
}
