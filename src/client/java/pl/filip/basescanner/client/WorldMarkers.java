package pl.filip.basescanner.client;

import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import pl.filip.basescanner.core.Mark;

/** Logout spoty i ulubione widoczne w swiecie (przez sciany). */
final class WorldMarkers {
    /** Dalsze punkty rysujemy jako napis w kierunku celu, zeby nie uciekly poza zasieg rysowania. */
    private static final double MAX_DRAW = 48;

    static void tick(Minecraft mc, Scanner scanner) {
        if (mc.level == null || mc.player == null) return;
        boolean logouts = scanner.settings.showLogouts && scanner.settings.logoutsInWorld;
        boolean favorites = scanner.settings.favoritesInWorld;
        if (!logouts && !favorites && scanner.target == null) return;
        try (var collection = mc.collectPerTickGizmos()) {
            Mark target = scanner.target;
            if (target != null) draw(mc, scanner, target, "Cel: " + target.name(), 0xFF00E5FF, 12);
            if (logouts) {
                for (Mark m : scanner.logouts) draw(mc, scanner, m, "Logout: " + m.name(), 0xFFFF5555, 1.8);
            }
            if (favorites) {
                for (Mark m : scanner.favorites) draw(mc, scanner, m, "★ " + m.name(), 0xFF000000 | m.color(), 1.0);
            }
        }
    }

    private static void draw(Minecraft mc, Scanner scanner, Mark m, String label, int color, double height) {
        if (!m.dimension().equals(scanner.dimension)) return;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 target = new Vec3(m.x() + 0.5, m.y() + height + 0.5, m.z() + 0.5);
        double distance = eye.distanceTo(target);
        Vec3 at = distance <= MAX_DRAW ? target : eye.add(target.subtract(eye).scale(MAX_DRAW / distance));
        if (distance <= MAX_DRAW) {
            Gizmos.cuboid(new AABB(m.x() + 0.2, m.y(), m.z() + 0.2, m.x() + 0.8, m.y() + height, m.z() + 0.8),
                    GizmoStyle.stroke(color, 2f)).setAlwaysOnTop();
        }
        float scale = (float) Math.max(0.4, Math.min(distance, MAX_DRAW) / 24);
        Gizmos.billboardText(label + " (" + (int) distance + " m)", at,
                TextGizmo.Style.forColorAndCentered(color).withScale(scale)).setAlwaysOnTop();
    }
}
