package com.syncmate.client.model;

import java.util.List;

public record FriendRequestsData(
        List<FriendRequestData> incoming,
        List<FriendRequestData> outgoing
) {}
