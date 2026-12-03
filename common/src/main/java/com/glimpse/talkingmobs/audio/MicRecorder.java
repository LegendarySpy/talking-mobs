package com.glimpse.talkingmobs.audio;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class MicRecorder {
	private static final AudioFormat FORMAT = new AudioFormat(16_000f, 16, 1, true, false);
	private static final int MAX_SECONDS = 30;

	private TargetDataLine line;
	private Thread pump;
	private ByteArrayOutputStream buffer;
	private volatile boolean recording;

	public static boolean isSupported() {
		return AudioSystem.isLineSupported(new DataLine.Info(TargetDataLine.class, FORMAT));
	}

	public synchronized void start() throws LineUnavailableException {
		if (recording) {
			return;
		}
		DataLine.Info info = new DataLine.Info(TargetDataLine.class, FORMAT);
		if (!AudioSystem.isLineSupported(info)) {
			throw new LineUnavailableException("No microphone available at 16 kHz mono");
		}
		line = (TargetDataLine) AudioSystem.getLine(info);
		line.open(FORMAT);
		line.start();

		buffer = new ByteArrayOutputStream();
		recording = true;

		int maxBytes = (int) (FORMAT.getFrameSize() * FORMAT.getFrameRate() * MAX_SECONDS);
		TargetDataLine capturing = line;
		ByteArrayOutputStream sink = buffer;
		pump = new Thread(() -> {
			byte[] chunk = new byte[4096];
			while (recording) {
				int read = capturing.read(chunk, 0, chunk.length);
				if (read > 0) {
					synchronized (sink) {
						if (sink.size() < maxBytes) {
							sink.write(chunk, 0, read);
						}
					}
				}
			}
		}, "talkingmobs-mic");
		pump.setDaemon(true);
		pump.start();
	}

	public synchronized Path stop() throws IOException {
		if (!recording) {
			return null;
		}
		recording = false;
		if (line != null) {
			line.stop();
			line.close();
			line = null;
		}
		if (pump != null) {
			try {
				pump.join(500);
			} catch (InterruptedException err) {
				Thread.currentThread().interrupt();
			}
			pump = null;
		}

		byte[] pcm;
		synchronized (buffer) {
			pcm = buffer.toByteArray();
		}
		buffer = null;

		if (pcm.length < FORMAT.getFrameSize() * FORMAT.getFrameRate() / 5) {
			return null;
		}
		return write(pcm);
	}

	public static Path silence(double seconds) throws IOException {
		int frames = (int) (FORMAT.getFrameRate() * seconds);
		return write(new byte[frames * FORMAT.getFrameSize()]);
	}

	private static Path write(byte[] pcm) throws IOException {
		Path wav = Files.createTempFile("talkingmobs-", ".wav");
		try (AudioInputStream stream = new AudioInputStream(
				new ByteArrayInputStream(pcm), FORMAT, pcm.length / FORMAT.getFrameSize())) {
			AudioSystem.write(stream, AudioFileFormat.Type.WAVE, wav.toFile());
		}
		return wav;
	}
}
