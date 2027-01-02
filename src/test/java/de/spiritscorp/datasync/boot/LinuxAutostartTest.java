package de.spiritscorp.datasync.boot;

/*-
 * 		Data Sync
 *
 * 		Copyright ©   2022    The Spirit
 * 		@email                        thespirit@spiritscorp.network
 *
 * 		This program is free software; you can redistribute it and/or modify
 * 		it under the terms of the GNU General Public License as published by
 * 		the Free Software Foundation; either version 3 of the License, or
 * 		(at your option) any later version.
 *
 * 		This program is distributed in the hope that it will be useful,
 * 		but WITHOUT ANY WARRANTY; without even the implied warranty of
 * 		MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * 		See the GNU General Public License for more details.
 *
 * 		You should have received a copy of the GNU General Public License
 * 		along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.AccessDeniedException;
import java.nio.file.CopyOption;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import de.spiritscorp.datasync.CLIFlags;
import de.spiritscorp.datasync.Main;
import de.spiritscorp.datasync.io.Debug;
import de.spiritscorp.datasync.io.PreferenceManager;

/**
 * Unit tests verifying Linux XDG autostart behavior of {@link AutostartManager}
 * using an in-memory Jimfs filesystem so no real disk paths are touched.
 *
 * @author Tom Spirit
 */
@SuppressWarnings( "PMD.ExcessiveImports" )
class LinuxAutostartTest {

	/** Simulated Linux user home directory inside Jimfs. */
	private static final String USER_TEST_HOME = "/home/tester";

	/** Simulated Linux {@code java} binary returned by the mocked {@link ProcessHandle}. */
	private static final String JAVA_TEST_PATH = "/usr/bin/java";

	/** Simulated Linux {@code jpackage} executable path created inside Jimfs when needed. */
	private static final String APP_TEST_PATH = "/opt/datasync/bin/datasync";

	/** Saved {@code os.name} property restored after each test. */
	private String originalOsName;

	/** Saved {@code user.home} property restored after each test. */
	private String originalUserHome;

	/** Saved {@code jpackage.app-path} property restored after each test. */
	private String originalAppPath;

	/** In-memory Unix-style Jimfs filesystem backing all file operations during a test. */
	private FileSystem fsys;

	/** Target path returned when {@link AutostartManager} resolves the JAR location via {@code Path.of(URI)}. */
	private Path jarPath;

	/** Expected location of the Linux desktop entry inside {@link #fsys}. */
	private Path expectedEntry;

	/** Expected location of the extracted Linux icon inside {@link #fsys}. */
	private Path expectedIconFile;

	/** Static mock for {@link Debug} suppressing output and enabling log verification. */
	private MockedStatic<Debug> debugMock;

	/** Static mock for {@link Main} controlling {@code isDebugToFile()}. */
	private MockedStatic<Main> mainMock;

	/** Static mock for {@link PreferenceManager} returning {@link #prefManager}. */
	private MockedStatic<PreferenceManager> prefManagerMock;

	/** Static mock for {@link Path} redirecting {@code Path.of(...)} calls into Jimfs. */
	private MockedStatic<Path> pathMock;

	/** Static mock for {@link ProcessHandle} returning a deterministic Linux Java binary path. */
	private MockedStatic<ProcessHandle> processHandleMock;

	/** Mocked {@link ProcessHandle.Info} allowing tests to override the simulated executable path. */
	private ProcessHandle.Info handleInfo;

	/** Mocked {@link PreferenceManager} instance controlling custom config directory settings. */
	private PreferenceManager prefManager;

	/**
	 * Initializes a Unix Jimfs filesystem, configures Linux system properties, and enables
	 * static mocks required for isolated Linux autostart tests.
	 */
	@BeforeEach
	void setUp() {
		originalOsName = System.getProperty( "os.name" );
		originalUserHome = System.getProperty( "user.home" );
		originalAppPath = System.getProperty( AutostartManager.JPKG_PATH_PROP );

		System.setProperty( "os.name", "Linux" );
		System.setProperty( "user.home", USER_TEST_HOME );
		System.clearProperty( AutostartManager.JPKG_PATH_PROP );

		fsys = Jimfs.newFileSystem( Configuration.unix() );
		jarPath = fsys.getPath( "/opt/datasync/datasync.jar" );
		expectedEntry = resolveExpectedConfigDir().resolve( LinuxAutostart.ENTRY_PATH );
		expectedIconFile = resolveExpectedDataDir().resolve( LinuxAutostart.ICON_DST );

		debugMock = mockStatic( Debug.class );
		mainMock = mockStatic( Main.class );
		mainMock.when( Main::isDebugToFile ).thenReturn( false );

		prefManager = mock( PreferenceManager.class );
		when( prefManager.isCustomConfigDir() ).thenReturn( false );
		prefManagerMock = mockStatic( PreferenceManager.class );
		prefManagerMock.when( PreferenceManager::getInstance ).thenReturn( prefManager );

		final ProcessHandle currentHandle = mock( ProcessHandle.class );
		handleInfo = mock( ProcessHandle.Info.class );
		when( currentHandle.info() ).thenReturn( handleInfo );
		when( handleInfo.command() ).thenReturn( Optional.of( JAVA_TEST_PATH ) );
		processHandleMock = mockStatic( ProcessHandle.class );
		processHandleMock.when( ProcessHandle::current ).thenReturn( currentHandle );

		pathMock = mockStatic( Path.class );
		pathMock.when( () -> Path.of( anyString(), any( String[].class ) ) ).thenAnswer( inv -> {
			final Object[] raw = inv.getRawArguments();
			final String first = (String) raw[0];
			final String[] more = raw[1] == null ? new String[0] : (String[]) raw[1];
			return fsys.getPath( first, more );
		} );
		pathMock.when( () -> Path.of( any( URI.class ) ) ).thenAnswer( _ -> jarPath );
	}

	/**
	 * Closes all Linux test mocks and the Jimfs filesystem, and restores modified system properties.
	 *
	 * @throws IOException if closing the Jimfs filesystem fails
	 */
	@AfterEach
	void tearDown() throws IOException {
		pathMock.close();
		processHandleMock.close();
		prefManagerMock.close();
		mainMock.close();
		debugMock.close();
		fsys.close();

		AutostartTestHelper.restoreProperty( "os.name", originalOsName );
		AutostartTestHelper.restoreProperty( "user.home", originalUserHome );
		AutostartTestHelper.restoreProperty( AutostartManager.JPKG_PATH_PROP, originalAppPath );
	}

	/**
	 * Creates a readable {@code jpackage} executable inside Jimfs, invokes {@code setAutostart(true)}
	 * on Linux, and verifies the complete generated {@code .desktop} file content including the mandatory
	 * {@code --boot-delay} flag, the extracted icon path, and {@code X-KDE-autostart-after=panel}.
	 *
	 * @throws IOException if creating the dummy executable or reading the entry fails
	 */
	@Test
	@DisplayName( "1. Should write full Linux desktop entry for jpackage image" )
	void setAutostartLinuxImageTest() throws IOException {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		createJimfsFile( fsys.getPath( APP_TEST_PATH ) );

		final boolean result = new AutostartManager().modAutostart( true );
		final String expectedIcon = expectedIconFile.toAbsolutePath().normalize().toString();
		final String expectedContent = LinuxAutostart.ENTRY_TEMPLATE.formatted(
				APP_TEST_PATH + " " + CLIFlags.BOOT_DELAY.getLongFlag(),
				expectedIcon
		);

		assertAll(
				"Linux jpackage image autostart entry",
				() -> assertTrue( result, "setAutostart(true) should succeed for an existing jpackage executable" ),
				() -> assertTrue( Files.exists( expectedEntry ), "Desktop entry must be created at " + expectedEntry ),
				() -> assertTrue( Files.exists( expectedIconFile ), "Application icon must be extracted to " + expectedIconFile ),
				() -> assertEquals( expectedContent, Files.readString( expectedEntry ), "Desktop entry must match template including Exec, Icon, and X-KDE-autostart-after=panel" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged when writing a valid Linux image entry" ) )
		);
	}

	/**
	 * Simulates JAR launch mode on Linux with both the mocked {@code /usr/bin/java} binary and the
	 * JAR archive present inside Jimfs. Verifies that {@code JAVA_ARGS} are split into separate unquoted
	 * arguments, followed by the JAR path and mandatory {@code --boot-delay} flag.
	 *
	 * @throws IOException if creating the dummy Java binary/JAR or reading the entry fails
	 */
	@Test
	@DisplayName( "2. Should write full Linux desktop entry for JAR launch mode" )
	void setAutostartLinuxJarTest() throws IOException {
		createJimfsFile( fsys.getPath( JAVA_TEST_PATH ) );
		createJimfsFile( jarPath );

		final boolean result = new AutostartManager().modAutostart( true );
		final String expectedExec = JAVA_TEST_PATH + " " + AutostartManager.JAVA_ARGS + " " + jarPath + " " + CLIFlags.BOOT_DELAY.getLongFlag();
		final String expectedContent = LinuxAutostart.ENTRY_TEMPLATE.formatted(
				expectedExec,
				expectedIconFile.toAbsolutePath().normalize().toString()
		);

		assertAll(
				"Linux JAR autostart entry",
				() -> assertTrue( result, "setAutostart(true) should succeed when java binary and JAR exist and are readable" ),
				() -> assertTrue( Files.exists( expectedEntry ), "Desktop entry must be created at " + expectedEntry ),
				() -> assertTrue( Files.exists( expectedIconFile ), "Application icon must be extracted to " + expectedIconFile ),
				() -> assertEquals( expectedContent, Files.readString( expectedEntry ), "JAR desktop entry must contain java binary, split JAVA_ARGS, JAR path, and boot-delay flag" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged when writing a valid Linux JAR entry" ) )
		);
	}

	/**
	 * Enables {@code Main.isDebugToFile()} and {@code PreferenceManager.isCustomConfigDir()} with a
	 * directory containing spaces and {@code "}, {@code `}, and {@code \} on Linux. Verifies that
	 * {@code --boot-delay}, {@code --debug-to-file}, and the escaped {@code --config-dir} argument
	 * are written accurately into {@code Exec=}.
	 *
	 * @throws IOException if creating the dummy executable or reading the entry fails
	 */
	@Test
	@DisplayName( "3. Should include optional flags and escape config-dir on Linux" )
	void setAutostartLinuxFlagsTest() throws IOException {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		createJimfsFile( fsys.getPath( APP_TEST_PATH ) );
		mainMock.when( Main::isDebugToFile ).thenReturn( true );
		when( prefManager.isCustomConfigDir() ).thenReturn( true );
		when( prefManager.getConfigPath() ).thenReturn( fsys.getPath( "/etc/custom cfg/a\"b`c\\d/config.xml" ) );

		final boolean result = new AutostartManager().modAutostart( true );
		final String expectedConfigArg = "\"/etc/custom cfg/a\\\\\"b\\\\`c\\\\\\\\d\"";
		final String expectedExec = APP_TEST_PATH + " "
				+ CLIFlags.BOOT_DELAY.getLongFlag() + " "
				+ CLIFlags.DEBUG_TO_FILE.getLongFlag() + " "
				+ CLIFlags.CONFIG_DIR.getLongFlag() + " " + expectedConfigArg;
		final String expectedContent = LinuxAutostart.ENTRY_TEMPLATE.formatted(
				expectedExec,
				expectedIconFile.toAbsolutePath().normalize().toString()
		);

		assertAll(
				"Linux optional flags and config-dir escaping",
				() -> assertTrue( result, "setAutostart(true) should succeed with optional debug and config-dir flags" ),
				() -> assertEquals( expectedContent, Files.readString( expectedEntry ), "Exec line must contain boot-delay, debug-to-file, and escaped config-dir path" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged when optional flags are valid" ) )
		);
	}

	/**
	 * Verifies that a valid absolute Linux {@code jpackage} path containing only spaces is accepted
	 * and wrapped in quotes for {@code Exec=} while keeping the rest of the entry intact.
	 *
	 * @throws IOException if creating the dummy executable or reading the entry fails
	 */
	@Test
	@DisplayName( "4. Should quote valid Linux executable path containing spaces" )
	void setAutostartLinuxSpacesTest() throws IOException {
		final String spacedAppPath = "/opt/My App/bin/datasync";
		System.setProperty( AutostartManager.JPKG_PATH_PROP, spacedAppPath );
		createJimfsFile( fsys.getPath( spacedAppPath ) );

		final boolean result = new AutostartManager().modAutostart( true );
		final String expectedContent = LinuxAutostart.ENTRY_TEMPLATE.formatted(
				"\"" + spacedAppPath + "\" " + CLIFlags.BOOT_DELAY.getLongFlag(),
				expectedIconFile.toAbsolutePath().normalize().toString()
		);

		assertAll(
				"Linux executable path with spaces",
				() -> assertTrue( result, "setAutostart(true) should accept an existing executable path containing spaces" ),
				() -> assertEquals( expectedContent, Files.readString( expectedEntry ), "Executable path with spaces must be quoted in Exec line" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged for a valid path containing spaces" ) )
		);
	}

	/**
	 * Feeds invalid {@code jpackage.app-path} values (forbidden characters such as {@code %}, {@code $},
	 * {@code "}, {@code `}, {@code \}, or relative paths) that even exist in Jimfs. Verifies that
	 * {@code AutostartManager} rejects every one of them without writing a desktop entry or icon.
	 *
	 * @param invalidPath rejected executable path value
	 * @throws IOException if creating the simulated file in Jimfs fails
	 */
	@ParameterizedTest( name = "[{index}] Rejected executable path: {arguments}" )
	@ValueSource( strings = {
			"/opt/My App/data$sync 100% \"x\" `y` \\z",
			"/opt/app%test/datasync",
			"/opt/app$home/datasync",
			"/opt/app\"bad/datasync",
			"/opt/app`bad/datasync",
			"/opt/app\\bad/datasync",
			"bin/datasync"
	} )
	@DisplayName( "5. Should reject invalid Linux executable paths" )
	void setAutostartLinuxInvalidPathTest( final String invalidPath ) throws IOException {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, invalidPath );
		createJimfsFile( fsys.getPath( invalidPath ) );

		final boolean result = new AutostartManager().modAutostart( true );

		assertAll(
				"Linux invalid executable rejection for: " + invalidPath,
				() -> assertFalse( result, "Invalid path must be rejected: " + invalidPath ),
				() -> assertFalse( Files.exists( expectedEntry ), "No desktop entry may be written for invalid path: " + invalidPath ),
				() -> assertFalse( Files.exists( expectedIconFile ), "No icon may be extracted when executable validation fails" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Error message must be logged for invalid path: " + invalidPath ) ),
				() -> debugMock.verify(
						() -> Debug.printException( eq( LinuxAutostart.class ), any( IllegalStateException.class ) ),
						times( 1 ).description( "IllegalStateException must be logged for invalid path: " + invalidPath )
				)
		);
	}

	/**
	 * Sets {@code jpackage.app-path} to a valid-looking but non-existent executable path on Linux.
	 * Verifies that {@code setAutostart(true)} refuses to write the desktop entry or extract the icon.
	 */
	@Test
	@DisplayName( "6. Should fail when Linux jpackage executable does not exist" )
	void setAutostartLinuxMissingExeTest() {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, "/opt/missing/bin/datasync" );

		final boolean result = new AutostartManager().modAutostart( true );

		assertAll(
				"Linux missing executable guard",
				() -> assertFalse( result, "setAutostart(true) must return false when executable does not exist" ),
				() -> assertFalse( Files.exists( expectedEntry ), "No desktop entry may be written for a missing executable" ),
				() -> assertFalse( Files.exists( expectedIconFile ), "No icon may be extracted for a missing executable" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Error message must be logged when executable is missing" ) ),
				() -> debugMock.verify(
						() -> Debug.printException( eq( LinuxAutostart.class ), any( IllegalStateException.class ) ),
						times( 1 ).description( "IllegalStateException must be logged when executable is missing" )
				)
		);
	}

	/**
	 * Overrides {@link ProcessHandle.Info#command()} in JAR mode with non-{@code java} or malformed
	 * binary paths that exist in Jimfs. Verifies that only a clean {@code java} binary is accepted.
	 *
	 * @param invalidJavaBin rejected binary path
	 * @throws IOException if creating the dummy binary or JAR fails
	 */
	@ParameterizedTest( name = "[{index}] Rejected Java binary: {arguments}" )
	@ValueSource( strings = { "/usr/bin/bash", "/usr/bin/java$bad" } )
	@DisplayName( "7. Should reject non-java or invalid Java binaries on Linux" )
	void setAutostartLinuxInvalidJavaBinTest( final String invalidJavaBin ) throws IOException {
		when( handleInfo.command() ).thenReturn( Optional.of( invalidJavaBin ) );
		createJimfsFile( fsys.getPath( invalidJavaBin ) );
		createJimfsFile( jarPath );

		final boolean result = new AutostartManager().modAutostart( true );

		assertAll(
				"Linux Java binary validation for: " + invalidJavaBin,
				() -> assertFalse( result, "Non-java or malformed binary must be rejected: " + invalidJavaBin ),
				() -> assertFalse( Files.exists( expectedEntry ), "No desktop entry may be written for invalid Java binary" ),
				() -> assertFalse( Files.exists( expectedIconFile ), "No icon may be extracted for invalid Java binary" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Error message must be logged for invalid Java binary" ) ),
				() -> debugMock.verify(
						() -> Debug.printException( eq( LinuxAutostart.class ), any( IllegalStateException.class ) ),
						times( 1 ).description( "IllegalStateException must be logged for invalid Java binary" )
				)
		);
	}

	/**
	 * Tests {@code null} and blank {@code jpackage.app-path} values while {@link #jarPath} resolves to
	 * a classes directory instead of a JAR file. Verifies safe failure without writing any files.
	 *
	 * @param appPath {@code null} or blank {@code jpackage.app-path} value
	 * @throws IOException if creating the dummy Java binary or directory fails
	 */
	@ParameterizedTest( name = "[{index}] Missing JAR with app-path: {arguments}" )
	@NullSource
	@ValueSource( strings = { "   " } )
	@SuppressWarnings( "PMD.ControlFlowInTest" )
	@DisplayName( "8. Should fail safely when JAR path is not a regular file" )
	void setAutostartLinuxMissingJarTest( final String appPath ) throws IOException {
		if( appPath == null )
			System.clearProperty( AutostartManager.JPKG_PATH_PROP );
		else
			System.setProperty( AutostartManager.JPKG_PATH_PROP, appPath );
		createJimfsFile( fsys.getPath( JAVA_TEST_PATH ) );
		jarPath = fsys.getPath( "/opt/datasync/classes" );
		Files.createDirectories( jarPath );

		final boolean result = new AutostartManager().modAutostart( true );

		assertAll(
				"Linux missing JAR guard",
				() -> assertFalse( result, "setAutostart(true) must return false when CodeSource resolves to a directory" ),
				() -> assertFalse( Files.exists( expectedEntry ), "No desktop entry may be written when JAR is missing" ),
				() -> assertFalse( Files.exists( expectedIconFile ), "No icon may be extracted when JAR is missing" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Error message must be logged when JAR is missing" ) ),
				() -> debugMock.verify(
						() -> Debug.printException( eq( LinuxAutostart.class ), any( IllegalStateException.class ) ),
						times( 1 ).description( "IllegalStateException must be logged when JAR is missing" )
				)
		);
	}

	/**
	 * Enables Linux autostart first to confirm the written desktop entry content and extracted icon, disables it once to verify removal of both files,
	 * and disables it again to verify idempotent cleanup when neither file exists.
	 *
	 * @throws IOException if creating the dummy executable or reading the entry fails
	 */
	@Test
	@DisplayName( "9. Should delete existing and ignore missing Linux entry on disable" )
	void setAutostartLinuxDisableTest() throws IOException {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		createJimfsFile( fsys.getPath( APP_TEST_PATH ) );
		final AutostartManager manager = new AutostartManager();

		final boolean enabled = manager.modAutostart( true );
		final String writtenContent = Files.readString( expectedEntry );
		final boolean iconCreated = Files.exists( expectedIconFile );
		final boolean disabledExisting = manager.modAutostart( false );
		final boolean entryRemoved = !Files.exists( expectedEntry );
		final boolean iconRemoved = !Files.exists( expectedIconFile );
		final boolean disabledMissing = manager.modAutostart( false );
		final String expectedContent = LinuxAutostart.ENTRY_TEMPLATE.formatted(
				APP_TEST_PATH + " " + CLIFlags.BOOT_DELAY.getLongFlag(),
				expectedIconFile.toAbsolutePath().normalize().toString()
		);

		assertAll(
				"Linux disable and idempotent cleanup",
				() -> assertTrue( enabled, "Initial enable call must succeed" ),
				() -> assertEquals( expectedContent, writtenContent, "Written desktop entry must match expected content before removal" ),
				() -> assertTrue( iconCreated, "Icon file must exist before disable removes it" ),
				() -> assertTrue( disabledExisting, "Disabling an existing autostart entry must return true" ),
				() -> assertTrue( entryRemoved, "Desktop entry must be deleted on disable" ),
				() -> assertTrue( iconRemoved, "Extracted icon must be deleted on disable" ),
				() -> assertTrue( disabledMissing, "Disabling again without existing files must still return true" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "Disabling existing or missing entries must not log errors" ) )
		);
	}

	/**
	 * Simulates a write-protected autostart directory by throwing {@link AccessDeniedException} from {@link Files#writeString}. Verifies that
	 * {@code setAutostart(true)} returns {@code false}, leaves no desktop entry behind, and logs both the error message and the exception.
	 *
	 * @throws IOException if creating the dummy executable fails
	 */
	@Test
	@DisplayName( "10. Should return false and log error on Linux write protection" )
	void setAutostartLinuxWriteErrorTest() throws IOException {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		createJimfsFile( fsys.getPath( APP_TEST_PATH ) );

		final boolean result;
		try( MockedStatic<Files> filesMock = mockStatic( Files.class, CALLS_REAL_METHODS ) ) {
			filesMock.when( () -> Files.writeString( any( Path.class ), anyString(), any( OpenOption[].class ) ) )
					.thenThrow( new AccessDeniedException( expectedEntry.toString() ) );
			result = new AutostartManager().modAutostart( true );
		}

		assertAll(
				"Linux write-protection handling",
				() -> assertFalse( result, "setAutostart(true) must return false when writing the entry is denied" ),
				() -> assertFalse( Files.exists( expectedEntry ), "Desktop entry must not exist after AccessDeniedException" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Error message must be logged on AccessDeniedException" ) ),
				() -> debugMock.verify(
						() -> Debug.printException( eq( LinuxAutostart.class ), any( AccessDeniedException.class ) ),
						times( 1 ).description( "AccessDeniedException must be logged" )
				)
		);
	}

	/**
	 * Forces {@link Files#copy} to throw {@link IOException} during icon extraction on Linux.
	 * Verifies that autostart registration still succeeds by falling back to
	 * {@link AutostartManager#DEFAULT_ICON} while logging the extraction error.
	 *
	 * @throws IOException if creating the dummy executable or reading the entry fails
	 */
	@Test
	@DisplayName( "11. Should fall back to default icon when extraction fails" )
	void setAutostartLinuxIconFallbackTest() throws IOException {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		createJimfsFile( fsys.getPath( APP_TEST_PATH ) );

		final boolean result;
		try( MockedStatic<Files> filesMock = mockStatic( Files.class, CALLS_REAL_METHODS ) ) {
			filesMock.when( () -> Files.copy( any( InputStream.class ), any( Path.class ), any( CopyOption[].class ) ) )
					.thenThrow( new IOException( "Icon write failed" ) );
			result = new AutostartManager().modAutostart( true );
		}
		final String expectedContent = LinuxAutostart.ENTRY_TEMPLATE.formatted(
				APP_TEST_PATH + " " + CLIFlags.BOOT_DELAY.getLongFlag(),
				LinuxAutostart.DEFAULT_ICON
		);

		assertAll(
				"Linux icon extraction fallback",
				() -> assertTrue( result, "Autostart creation should still succeed when icon copying fails" ),
				() -> assertEquals( expectedContent, Files.readString( expectedEntry ), "Desktop entry must fall back to DEFAULT_ICON on extraction failure" ),
				() -> assertFalse( Files.exists( expectedIconFile ), "Failed icon copy must not leave an icon file behind" ),
				() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Icon extraction failure must log an error message" ) ),
				() -> debugMock.verify(
						() -> Debug.printException( eq( LinuxAutostart.class ), any( IOException.class ) ),
						times( 1 ).description( "IOException must be logged when icon copying fails" )
				)
		);
	}

	/**
	 * Creates parent directories and an empty regular file inside Jimfs.
	 *
	 * @param path target file path inside {@link #fsys}
	 * @throws IOException if directory or file creation fails
	 */
	private void createJimfsFile( final Path path ) throws IOException {
		Files.createDirectories( path.getParent() );
		Files.createFile( path );
	}

	/**
	 * Computes the expected XDG config base directory inside Jimfs matching the active environment.
	 *
	 * @return expected config directory path in {@link #fsys}
	 */
	private Path resolveExpectedConfigDir() {
		final String envValue = System.getenv( "XDG_CONFIG_HOME" );
		if( envValue != null && !envValue.isBlank() && fsys.getPath( envValue ).isAbsolute() ) return fsys.getPath( envValue );
		return fsys.getPath( USER_TEST_HOME, ".config" );
	}

	/**
	 * Computes the expected XDG data base directory inside Jimfs matching the active environment.
	 *
	 * @return expected data directory path in {@link #fsys}
	 */
	private Path resolveExpectedDataDir() {
		final String envValue = System.getenv( "XDG_DATA_HOME" );
		if( envValue != null && !envValue.isBlank() && fsys.getPath( envValue ).isAbsolute() ) return fsys.getPath( envValue );
		return fsys.getPath( USER_TEST_HOME, ".local", "share" );
	}
}
