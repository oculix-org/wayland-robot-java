package org.oculix.wayland.robot;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

import org.freedesktop.gstreamer.Buffer;
import org.freedesktop.gstreamer.Element;
import org.freedesktop.gstreamer.ElementFactory;
import org.freedesktop.gstreamer.FlowReturn;
import org.freedesktop.gstreamer.Gst;
import org.freedesktop.gstreamer.Pipeline;
import org.freedesktop.gstreamer.Sample;
import org.freedesktop.gstreamer.Structure;
import org.freedesktop.gstreamer.Version;
import org.freedesktop.gstreamer.elements.AppSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads a portal screen-cast stream through GStreamer and keeps its latest frame.
 *
 * <p>The pipeline is {@code pipewiresrc ! videoconvert ! appsink}: the portal's
 * PipeWire file descriptor and the stream's node id go to {@code pipewiresrc},
 * {@code videoconvert} turns whatever the compositor sends into BGRx, and every
 * frame that reaches the sink replaces the previous one. A compositor only sends a
 * frame when the screen changes, so the kept frame is the current screen even when
 * nothing has arrived for a while.
 *
 * <p>Needs GStreamer 1.16 or later and its PipeWire plugin on the machine
 * ({@code gstreamer1.0-pipewire} on Debian and Ubuntu).
 */
final class PipeWireCapture implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(PipeWireCapture.class);

    private static final String SINK_NAME = "wrjsink";

    /** One frame in BGRx, read as little-endian ints: 0x00RRGGBB, ready for TYPE_INT_RGB. */
    private static final class Frame {
        final int width;
        final int height;
        final int[] pixels;

        Frame(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
        }
    }

    private final Pipeline pipeline;
    private final Object lock = new Object();
    private Frame latest;
    private boolean closed;

    /**
     * Starts reading a stream.
     *
     * @param pipeWireFd the file descriptor returned by {@code OpenPipeWireRemote}
     * @param nodeId the PipeWire node id of the stream, from the {@code Start} response
     * @throws WaylandRobotException if GStreamer or its PipeWire plugin is missing,
     *     or the pipeline does not start
     */
    PipeWireCapture(int pipeWireFd, long nodeId) {
        this("fd=" + pipeWireFd + " ", nodeId);
    }

    /**
     * Starts reading a stream on the session's default PipeWire daemon, as mutter's
     * own screen-cast streams are.
     *
     * @param nodeId the PipeWire node id of the stream
     * @throws WaylandRobotException if GStreamer or its PipeWire plugin is missing,
     *     or the pipeline does not start
     */
    PipeWireCapture(long nodeId) {
        this("", nodeId);
    }

    private PipeWireCapture(String remote, long nodeId) {
        try {
            synchronized (Gst.class) {
                if (!Gst.isInitialized()) {
                    Gst.init(Version.of(1, 16), "wayland-robot-java");
                }
            }
            requireElement("pipewiresrc", "GStreamer's PipeWire plugin (gstreamer1.0-pipewire on Debian and Ubuntu)");
            requireElement("videoconvert", "GStreamer's base plugins (gstreamer1.0-plugins-base on Debian and Ubuntu)");
            requireElement("appsink", "GStreamer's base plugins (gstreamer1.0-plugins-base on Debian and Ubuntu)");
            String description = "pipewiresrc " + remote + "path=" + nodeId + " do-timestamp=true"
                    + " ! videoconvert ! video/x-raw,format=BGRx"
                    + " ! appsink name=" + SINK_NAME + " emit-signals=true max-buffers=1 drop=true sync=false";
            Element parsed = Gst.parseLaunch(description);
            if (!(parsed instanceof Pipeline)) {
                throw new WaylandRobotException("GStreamer did not build a pipeline from: " + description);
            }
            pipeline = (Pipeline) parsed;
            AppSink sink = (AppSink) pipeline.getElementByName(SINK_NAME);
            sink.connect((AppSink.NEW_SAMPLE) this::onSample);
            pipeline.play();
            LOG.debug("Reading screen-cast node {} through {}", nodeId, description);
        } catch (WaylandRobotException e) {
            throw e;
        } catch (Throwable e) {
            throw new WaylandRobotException("Cannot read the screen-cast stream with GStreamer"
                    + " (are GStreamer and its PipeWire plugin installed?)", e);
        }
    }

    /**
     * Checks that GStreamer has an element before a pipeline names it.
     *
     * <p>A pipeline description that names a missing element must never reach
     * {@code Gst.parseLaunch}: gst1-java-core 1.4.0 reads the resulting error after
     * freeing it, which kills the JVM with a segmentation fault instead of raising
     * an exception.
     *
     * @param name the element, such as {@code pipewiresrc}
     * @param provider what to install to get it, for the message
     * @throws WaylandRobotException if GStreamer does not have the element
     */
    private static void requireElement(String name, String provider) {
        ElementFactory factory;
        try {
            factory = ElementFactory.find(name);
        } catch (IllegalArgumentException e) {
            factory = null;
        }
        if (factory == null) {
            throw new WaylandRobotException("GStreamer has no '" + name + "' element: install " + provider);
        }
    }

    /**
     * Copies part of the latest frame, waiting for the first frame if none has
     * arrived yet.
     *
     * @param area the area to copy, in stream pixels; clipped to the frame
     * @param timeoutMs how long to wait for the first frame
     * @return a new image of the clipped area
     * @throws WaylandRobotException if no frame arrives in time, the area is outside
     *     the frame, or the capture is closed
     */
    BufferedImage capture(Rectangle area, long timeoutMs) {
        Frame frame = awaitFrame(timeoutMs);
        Rectangle clipped = area.intersection(new Rectangle(0, 0, frame.width, frame.height));
        if (clipped.isEmpty()) {
            throw new WaylandRobotException("Capture area " + area + " is outside the "
                    + frame.width + "x" + frame.height + " stream");
        }
        BufferedImage image = new BufferedImage(clipped.width, clipped.height, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, clipped.width, clipped.height,
                frame.pixels, clipped.y * frame.width + clipped.x, frame.width);
        return image;
    }

    /**
     * The size of the stream's frames, in pixels, waiting for the first frame if
     * none has arrived yet. On a scaled display it differs from the size the
     * compositor announces for the stream, which is in its logical coordinates.
     *
     * @param timeoutMs how long to wait for the first frame
     * @return width and height of a frame
     * @throws WaylandRobotException if no frame arrives in time, or the capture is closed
     */
    java.awt.Dimension frameSize(long timeoutMs) {
        Frame frame = awaitFrame(timeoutMs);
        return new java.awt.Dimension(frame.width, frame.height);
    }

    /** The latest frame, waiting for the first one. */
    private Frame awaitFrame(long timeoutMs) {
        synchronized (lock) {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (latest == null && !closed) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    throw new WaylandRobotException("No frame from the screen-cast stream after " + timeoutMs + " ms");
                }
                try {
                    lock.wait(left);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new WaylandRobotException("Interrupted while waiting for the first frame", ie);
                }
            }
            if (closed) {
                throw new WaylandRobotException("The screen capture is closed");
            }
            return latest;
        }
    }

    /** Stops the pipeline. Idempotent. */
    @Override
    public void close() {
        synchronized (lock) {
            if (closed) return;
            closed = true;
            lock.notifyAll();
        }
        try {
            pipeline.stop();
            pipeline.dispose();
        } catch (Exception e) {
            LOG.warn("Stopping the GStreamer pipeline raised", e);
        }
    }

    // Runs on a GStreamer streaming thread.
    private FlowReturn onSample(AppSink sink) {
        Sample sample = sink.pullSample();
        if (sample == null) {
            return FlowReturn.OK;
        }
        try {
            Structure caps = sample.getCaps().getStructure(0);
            int width = caps.getInteger("width");
            int height = caps.getInteger("height");
            Buffer buffer = sample.getBuffer();
            ByteBuffer bytes = buffer.map(false);
            try {
                // Rows may be padded: derive the stride from the buffer size.
                int stridePx = bytes.remaining() / height / 4;
                IntBuffer ints = bytes.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
                int[] pixels = new int[width * height];
                for (int y = 0; y < height; y++) {
                    ints.position(y * stridePx);
                    ints.get(pixels, y * width, width);
                }
                synchronized (lock) {
                    latest = new Frame(width, height, pixels);
                    lock.notifyAll();
                }
            } finally {
                buffer.unmap();
            }
        } catch (Exception e) {
            LOG.warn("Dropping a screen-cast frame that could not be read", e);
        } finally {
            sample.dispose();
        }
        return FlowReturn.OK;
    }
}
