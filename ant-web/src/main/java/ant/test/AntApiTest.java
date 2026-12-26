package ant.test;

import ant.data.AntDataExtension;
import ant.junit.AntWebExtension;
import org.junit.jupiter.api.extension.ExtendWith;

/** Uses the shared Ant lifecycle without starting Playwright or installing web fixtures. */
@ExtendWith({AntDataExtension.class, AntWebExtension.class})
public abstract class AntApiTest {}
