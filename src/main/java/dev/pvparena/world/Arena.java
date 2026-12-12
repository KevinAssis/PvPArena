package dev.pvparena.world;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public final class Arena {
    public static final BuilderCodec<Arena> CODEC = BuilderCodec.builder(Arena.class, Arena::new)
        .append(new KeyedCodec<>("X", Codec.INTEGER), Arena::x, Arena::x).add()
        .append(new KeyedCodec<>("Y", Codec.INTEGER), Arena::y, Arena::y).add()
        .append(new KeyedCodec<>("Z", Codec.INTEGER), Arena::z, Arena::z).add()
        .append(new KeyedCodec<>("Radius", Codec.INTEGER), Arena::radius, Arena::radius).add()
        .build();

    private int x;
    private int y;
    private int z;
    private int radius;

    boolean containsColumn(int x, int z) {
        double dx = (double) x - this.x;
        double dz = (double) z - this.z;
        return dx * dx + dz * dz <= (double) radius * radius;
    }

    boolean containsPosition(double x, double y, double z) {
        return containsBlock(x - 0.5, y - 0.5, z - 0.5);
    }

    boolean overlaps(Arena other) {
        double dx = (double) x - other.x;
        double dy = (double) y - other.y;
        double dz = (double) z - other.z;
        double sum = (double) radius + other.radius;
        return dx * dx + dy * dy + dz * dz <= sum * sum;
    }

    boolean containsBlock(double x, double y, double z) {
        double dx = (double) x - this.x;
        double dy = (double) y - this.y;
        double dz = (double) z - this.z;
        return dx * dx + dy * dy + dz * dz <= (double) radius * radius;
    }
}
