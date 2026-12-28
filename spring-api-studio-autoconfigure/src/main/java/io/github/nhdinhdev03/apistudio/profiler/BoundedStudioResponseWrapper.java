package io.github.nhdinhdev03.apistudio.profiler;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Bounded {@link HttpServletResponseWrapper} that buffers up to a configurable byte cap so
 * profiler summary headers can be attached before committing normal responses, while seamlessly
 * switching to direct pass-through streaming for SSE, binary downloads, WebSockets, explicit
 * flushes, or payloads exceeding the cap.
 */
public class BoundedStudioResponseWrapper extends HttpServletResponseWrapper {

    private final int maxBufferBytes;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

    private boolean passThrough;
    private boolean outputStreamReturned;
    private boolean writerReturned;
    private ServletOutputStream wrappedStream;
    private PrintWriter wrappedWriter;

    public BoundedStudioResponseWrapper(HttpServletResponse response, int maxBufferBytes) {
        super(response);
        this.maxBufferBytes = Math.max(0, maxBufferBytes);
        this.passThrough = this.maxBufferBytes == 0 || isStreamingContentType(response.getContentType());
    }

    @Override
    public void setContentType(String type) {
        super.setContentType(type);
        if (isStreamingContentType(type)) {
            enablePassThroughIfEmpty();
        }
    }

    @Override
    public void setHeader(String name, String value) {
        super.setHeader(name, value);
        if ("Content-Type".equalsIgnoreCase(name) && isStreamingContentType(value)) {
            enablePassThroughIfEmpty();
        }
    }

    @Override
    public void addHeader(String name, String value) {
        super.addHeader(name, value);
        if ("Content-Type".equalsIgnoreCase(name) && isStreamingContentType(value)) {
            enablePassThroughIfEmpty();
        }
    }

    @Override
    public void setContentLength(int len) {
        if (len > maxBufferBytes) {
            enablePassThroughIfEmpty();
        }
        super.setContentLength(len);
    }

    @Override
    public void setContentLengthLong(long len) {
        if (len > maxBufferBytes) {
            enablePassThroughIfEmpty();
        }
        super.setContentLengthLong(len);
    }

    @Override
    public void sendError(int sc) throws IOException {
        passThrough = true;
        buffer.reset();
        super.sendError(sc);
    }

    @Override
    public void sendError(int sc, String msg) throws IOException {
        passThrough = true;
        buffer.reset();
        super.sendError(sc, msg);
    }

    @Override
    public void sendRedirect(String location) throws IOException {
        passThrough = true;
        buffer.reset();
        super.sendRedirect(location);
    }

    @Override
    public ServletOutputStream getOutputStream() throws IOException {
        if (writerReturned) {
            throw new IllegalStateException("getWriter() has already been called for this response");
        }
        outputStreamReturned = true;
        return ensureOutputStream();
    }

    @Override
    public PrintWriter getWriter() throws IOException {
        if (outputStreamReturned) {
            throw new IllegalStateException("getOutputStream() has already been called for this response");
        }
        writerReturned = true;
        if (wrappedWriter == null) {
            wrappedWriter = new PrintWriter(new OutputStreamWriter(ensureOutputStream(), resolveCharset()));
        }
        return wrappedWriter;
    }

    @Override
    public void flushBuffer() throws IOException {
        if (wrappedWriter != null) {
            wrappedWriter.flush();
        }
        switchToPassThrough();
        super.flushBuffer();
    }

    @Override
    public void resetBuffer() {
        if (!passThrough && !isCommitted()) {
            buffer.reset();
            return;
        }
        super.resetBuffer();
    }

    @Override
    public void reset() {
        if (!passThrough && !isCommitted()) {
            buffer.reset();
        }
        super.reset();
    }

    /**
     * Flushes any buffered bytes to the underlying response stream when not already streaming
     * or committed.
     */
    public void copyBodyToResponse() throws IOException {
        if (wrappedWriter != null) {
            wrappedWriter.flush();
        }
        if (passThrough || isCommitted()) {
            return;
        }
        if (buffer.size() > 0) {
            byte[] bytes = buffer.toByteArray();
            buffer.reset();
            if (getHeader("Content-Length") == null) {
                super.setContentLength(bytes.length);
            }
            ServletOutputStream raw = super.getOutputStream();
            raw.write(bytes);
            raw.flush();
        }
    }

    /**
     * Returns {@code true} if the wrapper has bypassed or overflowed into direct streaming pass-through.
     */
    public boolean isPassThrough() {
        return passThrough;
    }

    private ServletOutputStream ensureOutputStream() {
        if (wrappedStream == null) {
            wrappedStream = new BoundedServletOutputStream();
        }
        return wrappedStream;
    }

    private void enablePassThroughIfEmpty() {
        if (buffer.size() == 0) {
            passThrough = true;
        }
    }

    public void switchToPassThrough() throws IOException {
        if (passThrough) {
            return;
        }
        passThrough = true;
        if (buffer.size() > 0) {
            ServletOutputStream raw = super.getOutputStream();
            buffer.writeTo(raw);
            buffer.reset();
        }
    }

    private Charset resolveCharset() {
        String encoding = getCharacterEncoding();
        if (encoding == null || encoding.isBlank()) {
            return StandardCharsets.ISO_8859_1;
        }
        return Charset.forName(encoding);
    }

    private static boolean isStreamingContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return false;
        }
        String lower = contentType.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("text/event-stream") || lower.startsWith("application/octet-stream");
    }

    private final class BoundedServletOutputStream extends ServletOutputStream {

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setWriteListener(WriteListener writeListener) {
            try {
                switchToPassThrough();
                BoundedStudioResponseWrapper.super.getOutputStream().setWriteListener(writeListener);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to attach WriteListener", e);
            }
        }

        @Override
        public void write(int b) throws IOException {
            if (passThrough) {
                BoundedStudioResponseWrapper.super.getOutputStream().write(b);
                return;
            }
            if (buffer.size() + 1 > maxBufferBytes) {
                switchToPassThrough();
                BoundedStudioResponseWrapper.super.getOutputStream().write(b);
                return;
            }
            buffer.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (passThrough) {
                BoundedStudioResponseWrapper.super.getOutputStream().write(b, off, len);
                return;
            }
            if (len > maxBufferBytes - buffer.size()) {
                switchToPassThrough();
                BoundedStudioResponseWrapper.super.getOutputStream().write(b, off, len);
                return;
            }
            buffer.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            if (passThrough) {
                BoundedStudioResponseWrapper.super.getOutputStream().flush();
            }
        }
    }
}
