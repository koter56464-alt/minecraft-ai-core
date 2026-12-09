package dev.mcaicore.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.lwjgl.sdl.SDLMouse;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class C3PhysicalInput {
    private C3PhysicalInput() { }

    static boolean isMouseDown(int button) {
        return isMouseDown(button, SDLMouse.SDL_GetMouseState(null, null));
    }

    static boolean isMouseDown(int button, int state) {
        return button >= 1 && button <= Integer.SIZE && (state & (1 << (button - 1))) != 0;
    }

    static final class GuiPresses {
        private final Set<InputConstants.Key> held = new HashSet<>();

        boolean observe(InputConstants.Key key, int action, boolean guiOpen) {
            if (action == InputConstants.RELEASE || (action == InputConstants.PRESS && !guiOpen)) {
                held.remove(key);
            } else if (action == InputConstants.PRESS) {
                held.add(key);
            }
            return !guiOpen && action == InputConstants.REPEAT && held.contains(key);
        }

        boolean contains(InputConstants.Key key) {
            return held.contains(key);
        }

        void clearRestoredMappings() {
            held.forEach(key -> KeyMapping.set(key, false));
        }
    }

    static final class FoodUseOverride {
        private boolean held;

        void hold(Consumer<Boolean> key) {
            key.accept(true);
            held = true;
        }

        void release(BooleanSupplier physical, Consumer<Boolean> key) {
            if (!held) return;
            held = false;
            key.accept(physical.getAsBoolean());
        }
    }
}
