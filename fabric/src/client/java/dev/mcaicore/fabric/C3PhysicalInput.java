package dev.mcaicore.fabric;

import org.lwjgl.sdl.SDLMouse;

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
