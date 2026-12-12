package net.minecraftforge.network;

import net.minecraftforge.eventbus.api.Event;

import java.util.concurrent.CompletableFuture;

public class NetworkEvent extends Event {

    public static final class Context {
        private final NetworkDirection direction;
        private final Object sender;
        private volatile boolean packetHandled;

        public Context(NetworkDirection direction, Object sender) {
            this.direction = direction;
            this.sender = sender;
        }

        public CompletableFuture<Void> enqueueWork(Runnable runnable) {
            runnable.run();
            return CompletableFuture.completedFuture(null);
        }

        public void setPacketHandled(boolean handled) {
            this.packetHandled = handled;
        }

        public boolean getPacketHandled() {
            return packetHandled;
        }

        public NetworkDirection getDirection() {
            return direction;
        }

        public Object getSender() {
            return sender;
        }
    }
}
