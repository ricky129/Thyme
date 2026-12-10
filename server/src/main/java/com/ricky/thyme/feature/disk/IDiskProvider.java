package com.ricky.thyme.feature.disk;

import java.io.IOException;

public interface IDiskProvider {
    RDiskSnapshot read() throws IOException;
}
