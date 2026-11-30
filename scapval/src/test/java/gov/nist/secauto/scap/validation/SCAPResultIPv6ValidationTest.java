/**
 * Portions of this software was developed by employees of the National Institute
 * of Standards and Technology (NIST), an agency of the Federal Government and is
 * being made available as a public service. Pursuant to title 17 United States
 * Code Section 105, works of NIST employees are not subject to copyright
 * protection in the United States. This software may be subject to foreign
 * copyright. Permission in the United States and in foreign countries, to the
 * extent that NIST may hold copyright, to use, copy, modify, create derivative
 * works, and distribute this software and its documentation without fee is hereby
 * granted on a non-exclusive basis, provided that this notice and disclaimer
 * of warranty appears in all copies.
 *
 * THE SOFTWARE IS PROVIDED 'AS IS' WITHOUT ANY WARRANTY OF ANY KIND, EITHER
 * EXPRESSED, IMPLIED, OR STATUTORY, INCLUDING, BUT NOT LIMITED TO, ANY WARRANTY
 * THAT THE SOFTWARE WILL CONFORM TO SPECIFICATIONS, ANY IMPLIED WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE, AND FREEDOM FROM
 * INFRINGEMENT, AND ANY WARRANTY THAT THE DOCUMENTATION WILL CONFORM TO THE
 * SOFTWARE, OR ANY WARRANTY THAT THE SOFTWARE WILL BE ERROR FREE.  IN NO EVENT
 * SHALL NIST BE LIABLE FOR ANY DAMAGES, INCLUDING, BUT NOT LIMITED TO, DIRECT,
 * INDIRECT, SPECIAL OR CONSEQUENTIAL DAMAGES, ARISING OUT OF, RESULTING FROM,
 * OR IN ANY WAY CONNECTED WITH THIS SOFTWARE, WHETHER OR NOT BASED UPON WARRANTY,
 * CONTRACT, TORT, OR OTHERWISE, WHETHER OR NOT INJURY WAS SUSTAINED BY PERSONS OR
 * PROPERTY OR OTHERWISE, AND WHETHER OR NOT LOSS WAS SUSTAINED FROM, OR AROSE OUT
 * OF THE RESULTS OF, OR USE OF, THE SOFTWARE OR SERVICES PROVIDED HEREUNDER.
 */

package gov.nist.secauto.scap.validation;

import gov.nist.secauto.decima.core.assessment.result.BaseRequirementResult;
import gov.nist.secauto.decima.core.assessment.result.ResultStatus;
import gov.nist.secauto.decima.core.classpath.ClasspathHandler;

import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

@RunWith(Parameterized.class)
public class SCAPResultIPv6ValidationTest {

  private static final Path CANDIDATES = Path.of("src/test/resources/candidates");
  private static final List<String> ACCEPTED_ADDRESSES = List.of(
      "::1", "::", "fe80::4993:d7b5:3bd2:eb76", "fd9d:4c4b:dc70:d536::ff00", "2001:db8::",
      "0:0:0:0:0:0:0:1", "fe80::1%lo0", "::ffff:192.0.2.1", "64:ff9b::192.0.2.33");
  private static final List<String> REJECTED_ADDRESSES = List.of(
      "fe80:::1", "1::2::3", "12345::1", "1:2:3:4:5:6:7:8:9", "g::1", "::1/128", "fe80::1%", "192.168.1.1");

  @Parameterized.Parameters(name = "{0}")
  public static Object[][] versions() {
    return new Object[][] { { SCAPVersion.V1_2 }, { SCAPVersion.V1_3 }, { SCAPVersion.V1_4 } };
  }

  private final SCAPVersion version;

  public SCAPResultIPv6ValidationTest(SCAPVersion version) {
    this.version = version;
  }

  @BeforeClass
  public static void initialize() {
    ClasspathHandler.initialize();
  }

  @Test
  public void fixturePassesResultSchemaValidation() throws Exception {
    BaseRequirementResult result = validateArf(readFixture());
    Assert.assertEquals("Fixture RES-363 status", ResultStatus.PASS, result.getStatus());
  }

  @Test
  public void resultAcceptsValidIPv6Addresses() throws Exception {
    BaseRequirementResult result = validateArf(withAddresses(readFixture(), ACCEPTED_ADDRESSES));
    Assert.assertEquals("RES-363 status for " + ACCEPTED_ADDRESSES, ResultStatus.PASS, result.getStatus());
  }

  @Test
  public void resultRejectsInvalidIPv6Addresses() throws Exception {
    BaseRequirementResult result = validateArf(withAddresses(readFixture(), REJECTED_ADDRESSES));
    Assert.assertEquals("RES-363 status for " + REJECTED_ADDRESSES, ResultStatus.FAIL, result.getStatus());
    List<String> messages = result.getDerivedRequirementResults().stream()
        .filter(derived -> "RES-363-1".equals(derived.getDerivedRequirement().getId()))
        .flatMap(derived -> derived.getTestResults().stream())
        .flatMap(test -> test.getResultValues().stream())
        .filter(message -> message.contains("'ipv6-type'"))
        .collect(Collectors.toList());
    for (String address : REJECTED_ADDRESSES) {
      Assert.assertTrue("RES-363-1 must report an ipv6-type error for " + address,
          messages.stream().anyMatch(message -> message.contains("'" + address + "'")));
    }
  }

  private String readFixture() throws Exception {
    if (version == SCAPVersion.V1_2) {
      return Files.readString(CANDIDATES.resolve("scap-12/arf/ARF-results.xml"));
    }

    String fixture = Files.readString(CANDIDATES.resolve("scap-14/ARF-results.xml"));
    if (version == SCAPVersion.V1_3) {
      // Derive the SCAP 1.3 fixture from the SCAP 1.4 ARF. Link to its embedded benchmark.
      return fixture.replace("scap-version=\"1.4\"", "scap-version=\"1.3\"")
          .replace("schematron-version=\"1.2\"", "schematron-version=\"1.3\"")
          .replace("style=\"SCAP_1.4\"", "style=\"SCAP_1.3\"")
          .replace(">5.12.2<", ">5.11.2<")
          .replace("file:/z:/SCAP-tools/content/SCAP-284/SCAP-284-datastream.xml#scap_gov.nist_cref_r3005-xccdf_01",
              "#scap_gov.nist_comp_r3005-xccdf_01");
    }
    return fixture;
  }

  private static String withAddresses(String fixture, List<String> addresses) {
    String connectionsEnd = "</ai:connections>";
    int index = fixture.indexOf(connectionsEnd);
    Assert.assertTrue("Fixture must contain asset connections", index >= 0);
    Assert.assertEquals("Fixture must contain one connections element", index, fixture.lastIndexOf(connectionsEnd));

    String connections = addresses.stream()
        .map(address -> "<ai:connection><ai:ip-address><ai:ip-v6>" + address
            + "</ai:ip-v6></ai:ip-address></ai:connection>\n")
        .collect(Collectors.joining());
    return fixture.replace(connectionsEnd, connections + connectionsEnd);
  }

  private BaseRequirementResult validateArf(String fixture) throws Exception {
    Path testDirectory = Files.createTempDirectory("scapval-ipv6-");
    Path testFile = testDirectory.resolve("ARF-results.xml");
    try {
      Files.writeString(testFile, fixture);
      SCAPValAssessmentResults assessmentResults
          = new SCAPValWrapper.Builder().submissionType(Application.ContentType.RESULT)
              .scapVersion(version).submissionFileLocation(testFile.toString())
              .reportOutputDirectory(testDirectory.toString() + File.separator).run();
      BaseRequirementResult result = assessmentResults.getAssessmentResults().getBaseRequirementResult("RES-363");
      Assert.assertNotNull("RES-363 must be present", result);
      return result;
    } finally {
      Files.deleteIfExists(testFile);
      Files.deleteIfExists(testDirectory.resolve("validation-result.xml"));
      Files.deleteIfExists(testDirectory.resolve("validation-report.html"));
      Files.deleteIfExists(testDirectory);
    }
  }
}
