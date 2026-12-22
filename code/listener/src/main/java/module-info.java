// The loop of a message session: it polls, hands each message to the program's scaler, and deletes the message once
// the scaler is done with it. It knows only the contract.
module io.github.rhauswald.scalesets.listener {
    requires transitive io.github.rhauswald.scalesets;
    exports io.github.rhauswald.scalesets.listener;
}
