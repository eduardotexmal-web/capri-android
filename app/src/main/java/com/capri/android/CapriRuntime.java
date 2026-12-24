package com.capri.android;

public final class CapriRuntime {
    private static final CapriRuntime INSTANCE = new CapriRuntime();

    public final ChatService chatService = new ChatService();
    public final LocalGemmaService localGemmaService = new LocalGemmaService();

    private CapriRuntime() {}

    public static CapriRuntime getInstance() {
        return INSTANCE;
    }

    public void shutdown() {
        chatService.shutdown();
        localGemmaService.shutdown();
    }
}
