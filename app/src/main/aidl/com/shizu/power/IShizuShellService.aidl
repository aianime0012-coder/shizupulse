package com.shizu.power;

import android.os.Bundle;

interface IShizuShellService {
    void destroy() = 16777114;
    Bundle runCommand(String command) = 1;
    int getUid() = 2;
}
