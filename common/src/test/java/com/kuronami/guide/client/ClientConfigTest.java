package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The completion notice styles: chat sits between the action bar and off, and completion/reward stay independent. */
class ClientConfigTest {

    @Test
    void chatIsBetweenActionBarAndNone() {
        assertEquals(4, ClientConfig.NotificationStyle.values().length);
        assertSame(ClientConfig.NotificationStyle.TOAST, ClientConfig.NotificationStyle.values()[0]);
        assertSame(ClientConfig.NotificationStyle.ACTION_BAR, ClientConfig.NotificationStyle.values()[1]);
        assertSame(ClientConfig.NotificationStyle.CHAT, ClientConfig.NotificationStyle.values()[2]);
        assertSame(ClientConfig.NotificationStyle.NONE, ClientConfig.NotificationStyle.values()[3]);

        assertSame(ClientConfig.NotificationStyle.CHAT, ClientConfig.NotificationStyle.byId("chat"));
        assertSame(ClientConfig.NotificationStyle.TOAST, ClientConfig.NotificationStyle.byId("bogus"));
        assertSame(ClientConfig.NotificationStyle.CHAT, ClientConfig.NotificationStyle.ACTION_BAR.next());
        assertSame(ClientConfig.NotificationStyle.NONE, ClientConfig.NotificationStyle.CHAT.next());
        assertSame(ClientConfig.NotificationStyle.TOAST, ClientConfig.NotificationStyle.NONE.next());
    }

    @Test
    void completionAndRewardStylesAreIndependentStatics() {
        // the fields directly: the getters load the config file, which a unit test has no game dir for
        ClientConfig.NotificationStyle beforeCompletion = ClientConfig.notificationStyle;
        ClientConfig.NotificationStyle beforeReward = ClientConfig.rewardStyle;
        try {
            ClientConfig.notificationStyle = ClientConfig.NotificationStyle.CHAT;
            ClientConfig.rewardStyle = ClientConfig.NotificationStyle.NONE;
            assertSame(ClientConfig.NotificationStyle.CHAT, ClientConfig.notificationStyle);
            assertSame(ClientConfig.NotificationStyle.NONE, ClientConfig.rewardStyle);

            ClientConfig.notificationStyle = ClientConfig.NotificationStyle.ACTION_BAR;
            assertSame(ClientConfig.NotificationStyle.ACTION_BAR, ClientConfig.notificationStyle);
            assertSame(ClientConfig.NotificationStyle.NONE, ClientConfig.rewardStyle);
        } finally {
            ClientConfig.notificationStyle = beforeCompletion;
            ClientConfig.rewardStyle = beforeReward;
        }
    }
}
