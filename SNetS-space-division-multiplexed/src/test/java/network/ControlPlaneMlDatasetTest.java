package network;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class ControlPlaneMlDatasetTest {

    @Test
    public void neuralDatasetExportIsOptIn() {
        assertFalse(ControlPlane.isNeuralDatasetExportEnabled());
    }

    @Test
    public void sharedDiagnosticRowsCanBeAddedBySimulationWorkersSafely() throws Exception {
        List<String[]> rows = ControlPlane.linhas;
        rows.clear();
        int workers = 8;
        int rowsPerWorker = 2_000;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int worker = 0; worker < workers; worker++) {
                final int workerId = worker;
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int row = 0; row < rowsPerWorker; row++) {
                        rows.add(new String[] {Integer.toString(workerId), Integer.toString(row)});
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
            assertEquals(workers * rowsPerWorker, rows.size());
        } finally {
            executor.shutdownNow();
            rows.clear();
        }
    }
}
