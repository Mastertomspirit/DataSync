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
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import de.spiritscorp.datasync.CLIFlags;
import de.spiritscorp.datasync.Main;
import de.spiritscorp.datasync.io.Debug;
import de.spiritscorp.datasync.io.PreferenceManager;

/**
 * Unit tests verifying Windows registry autostart behavior of {@link AutostartManager}
 * by intercepting {@link ProcessBuilder} invocations without modifying the host registry.
 *
 * @author Tom Spirit
 */
@SuppressWarnings( { "PMD.AvoidDuplicateLiterals", "PMD.ExcessiveImports" } )
class WindowsAutostartTest {

	/** System property identifying the active operating system name. */
	private static final String OS_PROP = "os.name";

	/** System property providing the JVM binary directory for {@code javaw.exe}. */
	private static final String LIB_PROP = "sun.boot.library.path";

	/** Simulated Windows {@code jpackage} executable path passed to {@code reg.exe}. */
	private static final String APP_TEST_PATH = "C:\\Program Files\\DataSync\\DataSync.exe";

	/** Simulated Windows {@code sun.boot.library.path} pointing to the JVM binary directory. */
	private static final String JAVA_TEST_DIR = "C:\\Java\\jdk-25\\bin";

	/** Simulated Windows JAR command path passed via {@code sun.java.command}. */
	private static final String JAR_TEST_PATH = "C:\\Apps\\DataSync.jar";

	/** Saved {@code os.name} property restored after each test. */
	private String originalOsName;

	/** Saved {@code jpackage.app-path} property restored after each test. */
	private String originalAppPath;

	/** Saved {@code sun.boot.library.path} property restored after each test. */
	private String origLibPath;

	/** Static mock for {@link Debug} suppressing output and enabling log verification. */
	private MockedStatic<Debug> debugMock;

	/** Static mock for {@link Main} controlling {@code isDebugToFile()}. */
	private MockedStatic<Main> mainMock;

	/** Static mock for {@link PreferenceManager} returning {@link #prefManager}. */
	private MockedStatic<PreferenceManager> prefManagerMock;

	/** Mocked {@link PreferenceManager} instance controlling custom config directory settings. */
	private PreferenceManager prefManager;

	/**
	 * Configures Windows system properties and initializes static mocks for {@link Debug},
	 * {@link Main}, and {@link PreferenceManager}.
	 */
	@BeforeEach
	void setUp() {
		originalOsName = System.getProperty( OS_PROP );
		originalAppPath = System.getProperty( AutostartManager.JPKG_PATH_PROP );
		origLibPath = System.getProperty( LIB_PROP );

		System.setProperty( OS_PROP, "Windows" );
		System.clearProperty( AutostartManager.JPKG_PATH_PROP );
		System.clearProperty( LIB_PROP );

		debugMock = mockStatic( Debug.class );
		mainMock = mockStatic( Main.class );
		mainMock.when( Main::isDebugToFile ).thenReturn( false );

		prefManager = mock( PreferenceManager.class );
		when( prefManager.isCustomConfigDir() ).thenReturn( false );
		prefManagerMock = mockStatic( PreferenceManager.class );
		prefManagerMock.when( PreferenceManager::getInstance ).thenReturn( prefManager );
	}

	/**
	 * Closes all Windows test static mocks and restores modified system properties.
	 */
	@AfterEach
	void tearDown() {
		prefManagerMock.close();
		mainMock.close();
		debugMock.close();

		AutostartTestHelper.restoreProperty( OS_PROP, originalOsName );
		AutostartTestHelper.restoreProperty( AutostartManager.JPKG_PATH_PROP, originalAppPath );
		AutostartTestHelper.restoreProperty( LIB_PROP, origLibPath );
	}

	/**
	 * Intercepts {@link ProcessBuilder} creation on simulated Windows with {@code jpackage.app-path}
	 * set and verifies the exact {@code reg add} command list including {@code REG_SZ}, executable path,
	 * and the mandatory {@code --boot-delay} flag.
	 */
	@Test
	@DisplayName( "1. Should invoke reg add with payload for Windows image" )
	void setAutostartWindowsImageTest() {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		final List<List<String>> commands = new ArrayList<>();
		final Process mockProcess = mock( Process.class );

		try( MockedConstruction<ProcessBuilder> pbMock = mockProcessBuilder( commands, mockProcess, null ) ) {
			final boolean result = new AutostartManager().modAutostart( true );
			final List<String> expected = List.of(
					"reg", "add", WindowsAutostart.REG_RUN_KEY,
					"/v", "DataSync",
					"/t", "REG_SZ",
					"/d", APP_TEST_PATH + " " + CLIFlags.BOOT_DELAY.getLongFlag(),
					"/f" );

			assertAll(
					"Windows jpackage registry registration",
					() -> assertTrue( result, "setAutostart(true) should succeed when reg.exe starts" ),
					() -> assertEquals( 1, commands.size(), "Exactly one reg.exe process must be constructed" ),
					() -> assertEquals( expected, commands.get( 0 ), "reg add arguments must match the Windows jpackage payload" ),
					() -> verify( pbMock.constructed().get( 0 ), times( 1 ).description( "ProcessBuilder.start() must be called once for reg add" ) ).start(),
					() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged when reg add succeeds" ) ) );
		}
	}

	/**
	 * Intercepts {@link ProcessBuilder} creation on simulated Windows without {@code jpackage.app-path}.
	 * Verifies that {@code reg add} registers {@code javaw.exe}, {@link AutostartManager#JAVA_ARGS},
	 * the JAR path from {@code sun.java.command}, and {@code --boot-delay}.
	 *
	 * @throws URISyntaxException
	 */
	@Test
	@DisplayName( "2. Should invoke reg add with javaw command for Windows JAR" )
	void setAutostartWindowsJarTest() throws URISyntaxException {
		System.setProperty( LIB_PROP, JAVA_TEST_DIR );
		final AutostartManager manager = spy( new AutostartManager() );
		final Path jarPath = mock( Path.class );
		when( jarPath.toString() ).thenReturn( JAR_TEST_PATH );
		doReturn( jarPath ).when( manager ).resolveJarPath();
		final List<List<String>> commands = new ArrayList<>();
		final Process mockProcess = mock( Process.class );

		try( MockedConstruction<ProcessBuilder> pbMock = mockProcessBuilder( commands, mockProcess, null ) ) {
			final boolean result = new WindowsAutostart( manager ).configureWindowsAutostart( true );
			final String expectedPayload = JAVA_TEST_DIR + "\\javaw.exe " + AutostartManager.JAVA_ARGS + " " + JAR_TEST_PATH + " " + CLIFlags.BOOT_DELAY.getLongFlag();
			final List<String> expected = List.of(
					"reg", "add", WindowsAutostart.REG_RUN_KEY,
					"/v", "DataSync",
					"/t", "REG_SZ",
					"/d", expectedPayload,
					"/f" );

			assertAll(
					"Windows JAR registry registration",
					() -> assertTrue( result, "setAutostart(true) should succeed for Windows JAR launch mode" ),
					() -> assertEquals( 1, commands.size(), "Exactly one reg.exe process must be constructed" ),
					() -> assertEquals( expected, commands.get( 0 ), "reg add payload must contain javaw.exe, JAVA_ARGS, JAR path, and boot-delay flag" ),
					() -> verify( pbMock.constructed().get( 0 ), times( 1 ).description( "ProcessBuilder.start() must be called once for Windows JAR registration" ) ).start(),
					() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged when Windows JAR registration succeeds" ) ) );
		}
	}

	/**
	 * Enables {@code Main.isDebugToFile()} and {@code PreferenceManager.isCustomConfigDir()} on simulated
	 * Windows with a mocked config directory path and verifies that {@code reg add} appends
	 * {@code --debug-to-file} and {@code --config-dir} alongside the mandatory {@code --boot-delay} flag.
	 */
	@Test
	@DisplayName( "3. Should include optional flags in Windows reg add payload" )
	void setAutostartWindowsFlagsTest() {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		final Path configPath = mock( Path.class );
		final Path parentPath = mock( Path.class );
		when( configPath.getParent() ).thenReturn( parentPath );
		when( parentPath.toString() ).thenReturn( "C:\\custom\\datasync" );
		mainMock.when( Main::isDebugToFile ).thenReturn( true );
		when( prefManager.isCustomConfigDir() ).thenReturn( true );
		when( prefManager.getConfigPath() ).thenReturn( configPath );
		final List<List<String>> commands = new ArrayList<>();
		final Process mockProcess = mock( Process.class );

		try( MockedConstruction<ProcessBuilder> pbMock = mockProcessBuilder( commands, mockProcess, null ) ) {
			final boolean result = new AutostartManager().modAutostart( true );
			final String expectedPayload = APP_TEST_PATH + " "
					+ CLIFlags.BOOT_DELAY.getLongFlag() + " "
					+ CLIFlags.DEBUG_TO_FILE.getLongFlag() + " "
					+ CLIFlags.CONFIG_DIR.getLongFlag() + " C:\\custom\\datasync";
			final List<String> expected = List.of(
					"reg", "add", WindowsAutostart.REG_RUN_KEY,
					"/v", "DataSync",
					"/t", "REG_SZ",
					"/d", expectedPayload,
					"/f" );

			assertAll(
					"Windows optional boot flags",
					() -> assertTrue( result, "setAutostart(true) should succeed with optional flags enabled on Windows" ),
					() -> assertEquals( 1, commands.size(), "Exactly one reg.exe process must be constructed" ),
					() -> assertEquals( expected, commands.get( 0 ), "reg add payload must include boot-delay, debug-to-file, and config-dir" ),
					() -> verify( pbMock.constructed().get( 0 ), times( 1 ).description( "ProcessBuilder.start() must be called once with optional flags" ) ).start(),
					() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged when optional flags are added" ) ) );
		}
	}

	/**
	 * Intercepts {@link ProcessBuilder} creation when disabling autostart on simulated Windows and
	 * verifies the exact {@code reg delete} arguments targeting the {@code DataSync} Run value.
	 */
	@Test
	@DisplayName( "4. Should invoke reg delete when disabling Windows autostart" )
	void setAutostartWindowsDisableTest() {
		final List<List<String>> commands = new ArrayList<>();
		final Process mockProcess = mock( Process.class );

		try( MockedConstruction<ProcessBuilder> pbMock = mockProcessBuilder( commands, mockProcess, null ) ) {
			final boolean result = new AutostartManager().modAutostart( false );
			final List<String> expected = List.of( "reg", "delete", WindowsAutostart.REG_RUN_KEY, "/v", "DataSync", "/f" );

			assertAll(
					"Windows registry deletion",
					() -> assertTrue( result, "setAutostart(false) should succeed when reg delete starts" ),
					() -> assertEquals( 1, commands.size(), "Exactly one reg.exe process must be constructed" ),
					() -> assertEquals( expected, commands.get( 0 ), "reg delete arguments must target the DataSync Run value" ),
					() -> verify( pbMock.constructed().get( 0 ), times( 1 ).description( "ProcessBuilder.start() must be called once for reg delete" ) ).start(),
					() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), never().description( "No error should be logged when reg delete succeeds" ) ) );
		}
	}

	/**
	 * Forces {@link ProcessBuilder#start()} to throw {@link IOException} on simulated Windows and
	 * verifies that {@code setAutostart(true)} returns {@code false} and logs both the error message
	 * and the exception through {@link Debug}.
	 */
	@Test
	@DisplayName( "5. Should return false and log error when reg.exe fails" )
	void setAutostartWindowsIoErrorTest() {
		System.setProperty( AutostartManager.JPKG_PATH_PROP, APP_TEST_PATH );
		final List<List<String>> commands = new ArrayList<>();

		try( MockedConstruction<ProcessBuilder> pbMock = mockProcessBuilder( commands, null, new IOException( "reg.exe blocked" ) ) ) {
			final boolean result = new AutostartManager().modAutostart( true );

			assertAll(
					"Windows IO error handling",
					() -> assertFalse( result, "setAutostart(true) must return false when starting reg.exe throws IOException" ),
					() -> assertEquals( 1, commands.size(), "ProcessBuilder must have been attempted once" ),
					() -> verify( pbMock.constructed().get( 0 ), times( 1 ).description( "ProcessBuilder.start() must be invoked once before failing" ) ).start(),
					() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Error message must be logged when reg.exe fails to start" ) ),
					() -> debugMock.verify(
							() -> Debug.printException( eq( WindowsAutostart.class ), any( IOException.class ) ),
							times( 1 ).description( "IOException must be logged when reg.exe fails to start" ) ) );
		}
	}

	/**
	 * Forces {@link AutostartManager#resolveJarPath()} to throw {@link URISyntaxException} in JAR
	 * launch mode. Verifies that {@code configureWindowsAutostart(true)} returns {@code false},
	 * never starts {@code reg.exe}, and logs both the error message and exception via {@link Debug}.
	 *
	 * @throws URISyntaxException declared because stubbing {@code resolveJarPath()} declares it
	 */
	@Test
	@DisplayName( "6. Should return false and log error when resolving JAR path fails" )
	void configureWindowsJarErrorTest() throws URISyntaxException {
		final AutostartManager manager = spy( new AutostartManager() );
		doThrow( new URISyntaxException( "bad uri", "invalid" ) ).when( manager ).resolveJarPath();
		final List<List<String>> commands = new ArrayList<>();

		try( MockedConstruction<ProcessBuilder> pbMock = mockProcessBuilder( commands, null, null ) ) {
			final boolean result = new WindowsAutostart( manager ).configureWindowsAutostart( true );

			assertAll(
					"Windows JAR resolution error handling",
					() -> assertFalse( result, "configureWindowsAutostart(true) must return false when resolveJarPath() throws URISyntaxException" ),
					() -> assertTrue( commands.isEmpty(), "No reg.exe command must be prepared when JAR resolution fails" ),
					() -> assertTrue( pbMock.constructed().isEmpty(), "No ProcessBuilder must be created when JAR resolution fails" ),
					() -> debugMock.verify( () -> Debug.printError( anyString(), any() ), times( 1 ).description( "Error message must be logged when resolveJarPath() fails" ) ),
					() -> debugMock.verify(
							() -> Debug.printException( eq( WindowsAutostart.class ), any( URISyntaxException.class ) ),
							times( 1 ).description( "URISyntaxException must be logged when resolveJarPath() fails" ) ) );
		}
	}

	/**
	 * Creates a mocked {@link ProcessBuilder} construction context capturing passed command arrays
	 * and either returning {@code mockProcess} or throwing {@code startFailure} from {@code start()}.
	 *
	 * @param commands     collector receiving the argument list passed to each {@link ProcessBuilder}
	 * @param mockProcess  process returned by {@code start()} when {@code startFailure} is {@code null}
	 * @param startFailure optional {@link IOException} thrown by {@code start()}
	 * @return active {@link MockedConstruction} handle to be closed via try-with-resources
	 */
	private MockedConstruction<ProcessBuilder> mockProcessBuilder( final List<List<String>> commands, final Process mockProcess, final IOException startFailure ) {
		return mockConstruction( ProcessBuilder.class, ( mockPb, context ) -> {
			final Object firstArg = context.arguments().get( 0 );
			final List<String> args = firstArg instanceof final String[] array
					? List.of( array )
					: context.arguments().stream().map( String::valueOf ).toList();
			commands.add( args );
			if( startFailure != null )
				when( mockPb.start() ).thenThrow( startFailure );
			else
				when( mockPb.start() ).thenReturn( mockProcess );
		} );
	}
}
