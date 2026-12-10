package com.ricky.thyme.feature.network;

import java.io.IOException;

public interface INetworkProvider {
    RNetworkSnapshot read() throws IOException;
}
