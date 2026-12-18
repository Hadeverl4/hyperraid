package ace.actually.airraid.util;

import net.minecraft.entity.Entity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;

import java.util.Comparator;

/**
 * Keeps the chunks around a flying squad member ticking. Fast aircraft easily cross the edge of the
 * simulation distance while turning, where they would otherwise hang motionless in the air forever.
 */
public final class FlightTickets {
    public static final int REFRESH_TICKS = 5;
    /** Aircraft farther than this from every player are left to the normal rules. */
    private static final double MAX_PLAYER_DISTANCE = 256.0;
    /** Ticks the aircraft's own chunk and its direct neighbors. */
    private static final int RADIUS = 3;
    private static final ChunkTicketType<ChunkPos> TYPE = ChunkTicketType.create(
            "hyperraid_flight", Comparator.comparingLong(ChunkPos::toLong), 100);

    private FlightTickets() {}

    public static void refresh(ServerWorld world, Entity aircraft) {
        if (!world.isPlayerInRange(aircraft.getX(), aircraft.getY(), aircraft.getZ(), MAX_PLAYER_DISTANCE)) return;
        ChunkPos pos = aircraft.getChunkPos();
        world.getChunkManager().addTicket(TYPE, pos, RADIUS, pos);
    }
}
