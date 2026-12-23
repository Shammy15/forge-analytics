package forge.ai.simulation;

import forge.game.Game;
import forge.util.MyRandom;

import java.util.Random;
import java.util.function.BiFunction;

/** Runs a short decision check with an isolated board, stack, and random stream. */
public final class DecisionPreview {
    private DecisionPreview() {
    }

    public static <T> T run(Game game, BiFunction<Game, GameCopier, T> inspect) {
        Random liveRandom = MyRandom.getRandom();
        try {
            MyRandom.setRandom(new Random(0));
            GameCopier copier = new GameCopier(game).withStack(true);
            try {
                return inspect.apply(copier.makeCopy(), copier);
            } finally {
                copier.release();
            }
        } finally {
            MyRandom.setRandom(liveRandom);
        }
    }
}
