import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class LaunchSimulation {

    public static void main(GameConfig config) {

        int NUM_PLAYERS = config.numPlayers();
        int NUM_GAMES = config.numGames();
        int NUM_DUMMY = config.numDummy();

        // 1. Thread-safe storage: Every index is accessed by exactly one game ID
        double[] allTableWinnings = new double[NUM_GAMES];
        double[] allDummyWinnings = new double[NUM_GAMES];
        double[] allHoursSpent = new double[NUM_GAMES];

        int cores = Runtime.getRuntime().availableProcessors();
        int workerCount = Math.max(1, Math.min(cores, Math.max(1, NUM_GAMES)));
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        AtomicInteger nextGameId = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>(workerCount);

        System.out.println("Starting " + NUM_GAMES + " games across " + cores + " threads...");

        for (int w = 0; w < workerCount; w++) {
            futures.add(executor.submit(() -> {
                int gameId;
                while ((gameId = nextGameId.getAndIncrement()) < NUM_GAMES) {
                    ArrayList<BlackjackBot> players = new ArrayList<>(NUM_PLAYERS + NUM_DUMMY);
                    for (int j = 1; j <= NUM_PLAYERS; j++) {
                        players.add(new BlackjackBot(j));
                    }
                    for (int j = 1; j <= NUM_DUMMY; j++) {
                        players.add(new DummyBot(-j));
                    }

                    // Construct Game (and shuffle Deck) inside worker thread on demand
                    Game game = new Game(gameId, players, config);
                    game.run();

                    // Write to the specific index. No sync needed because gameId is unique.
                    allTableWinnings[gameId] = game.getWinnings();
                    allDummyWinnings[gameId] = game.getDummyWinnings();
                    allHoursSpent[gameId] = game.getHoursSpentCounting();
                }
            }));
        }

        executor.shutdown();

        try {
            for (Future<?> future : futures) {
                future.get();
            }
            executor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Simulation interrupted!", e);
        } catch (ExecutionException e) {
            executor.shutdownNow();
            throw new RuntimeException("Simulation worker failed!", e.getCause());
        }

        System.out.println("All simulations have successfully completed.");

        double sumWinnings = 0;
        double sumDummyWinnings = 0;
        double sumHours = 0;
        double highest = NUM_GAMES > 0 ? Double.NEGATIVE_INFINITY : 0;
        double lowest = NUM_GAMES > 0 ? Double.POSITIVE_INFINITY : 0;

        for (int i = 0; i < NUM_GAMES; i++) {
            double gameWinnings = allTableWinnings[i];
            sumWinnings += gameWinnings;
            sumDummyWinnings += allDummyWinnings[i];
            sumHours += allHoursSpent[i];

            if (gameWinnings > highest) {
                highest = gameWinnings;
            }
            if (gameWinnings < lowest) {
                lowest = gameWinnings;
            }
        }

        double avgWinnings = NUM_GAMES > 0 ? sumWinnings / NUM_GAMES : 0;
        double expectedHourlyValue = sumHours > 0 ? sumWinnings / sumHours : 0;

        System.out.println("Average table winnings per game: " + avgWinnings);
        System.out.println("Lowest table winnings in a game: " + lowest);
        System.out.println("Highest table winnings in a game: " + highest);
        System.out.println("Your Expected Earnings per hour is: " + expectedHourlyValue);

        if (NUM_DUMMY > 0) {
            double avgDummyWinnings = NUM_GAMES > 0 ? sumDummyWinnings / NUM_GAMES : 0;
            double dummyHourlyValue = sumHours > 0 ? sumDummyWinnings / sumHours : 0;
            System.out.println("Average dummy bot table winnings per game: " + avgDummyWinnings);
            System.out.println("Dummy bots Expected Earnings per hour is: " + dummyHourlyValue);
        }
    }
}