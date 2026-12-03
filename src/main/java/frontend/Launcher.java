/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * Launcher Class
 *
 * Thin JavaFX bootstrap wrapper that delegates to MainApp.main(). Kept separate
 * from MainApp (which extends Application) so IDE and packaged launch
 * configurations can start the frontend without JavaFX module-path errors.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 16, 2026.
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package frontend;

public class Launcher {
    /**
     * Application entry point that forwards command-line arguments to MainApp
     * to initialize the JavaFX runtime.
     *
     * @param args Command-line arguments passed at startup.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/16/2026
     */
    public static void main(String[] args) {
        // Delegate to MainApp so JavaFX initializes cleanly outside the Application subclass
        MainApp.main(args);
    }
}