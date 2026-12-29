package forge.gamemodes.replay;

import forge.game.event.GameEvent;
import forge.game.event.GameEventGameFinished;
import forge.gamemodes.net.ProtocolGuiGame;
import forge.gamemodes.net.TrackableSerializer;
import forge.trackable.Tracker;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A spectator that is never shown: it is fed like a remote client (state deltas and game events), and what it would
 * have sent over the wire goes into a replay file.
 */
final class RecordingGuiGame extends ProtocolGuiGame {
    private final ReplayRecorder recorder;
    private boolean simulation;

    RecordingGuiGame(final ReplayRecorder recorder0) {
        super(recorder0);
        recorder = recorder0;
    }

    void setSimulation() {
        simulation = true;
    }

    @Override
    protected List<Object> encodeEvents(final List<GameEvent> events, final Tracker tracker) {
        if (simulation) {
            // Keep the final board visible. The replay controls close the screen instead of a win/loss dialog.
            return TrackableSerializer.wrapEvents(events.stream().filter(e -> !(e instanceof GameEventGameFinished))
                    .collect(Collectors.toList()), tracker);
        }
        return TrackableSerializer.wrapEvents(events, tracker);
    }

    @Override
    protected void onTrackerBound(final Tracker tracker, final int consumerId) {
        recorder.setCodecTracker(tracker, consumerId);
    }
}
