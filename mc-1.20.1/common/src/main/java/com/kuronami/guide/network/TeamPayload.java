package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: the player's team and party invitations as JSON (TeamView), gzipped like the progress packet.
 * Small, but the same encoding keeps one shape for the two data packets.
 *
 * @param data gzip of the team JSON
 */
public record TeamPayload(byte[] data) implements GuidePayload {

    public static final int MAX = 64 * 1024;


    public static TeamPayload of(String json) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return new TeamPayload(out.toByteArray());
    }

    public String json() {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "team");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeByteArray(data() == null ? new byte[0] : data());
    }

    public static TeamPayload decode(FriendlyByteBuf buf) {
        byte[] data = buf.readByteArray(MAX);
        return new TeamPayload(data);
    }

}
