package com.metcode

import org.junit.Assert.assertEquals
import org.junit.Test

class CloudEncodingTest {

    @Test
    fun cuAndCombinedAcAsLayersMatchFirstAwsPlusExample() {
        val layers = listOf(
            CloudTypes.CloudLayer(amount = "1", typeLabel = "CU1", heightM = 1200),
            CloudTypes.CloudLayer(amount = "6", typeLabel = "AC,AS7", heightM = 3000)
        )

        val mainGroup = CloudTypes.derive(layers)
        val supplementaryGroups = listOf(
            SynopEncoder.groupCloudLayer(
                oktas = 1,
                genus = CloudTypes.genusDigit("CU1")!!,
                heightM = 1200
            ),
            SynopEncoder.groupCloudLayer(
                oktas = 6,
                genus = CloudTypes.genusDigit("AC,AS7")!!,
                heightM = 3000
            )
        )

        assertEquals(1, mainGroup.cl)
        assertEquals(7, mainGroup.cm)
        assertEquals(0, mainGroup.ch)
        assertEquals(listOf("81840", "86460"), supplementaryGroups)
    }

    @Test
    fun stratocumulusAndCirrostratusLayersMatchSecondAwsPlusExample() {
        val layers = listOf(
            CloudTypes.CloudLayer(amount = "3", typeLabel = "SC5", heightM = 1200),
            CloudTypes.CloudLayer(amount = "6", typeLabel = "CS6", heightM = 5700)
        )

        val mainGroup = CloudTypes.derive(layers)
        val supplementaryGroups = listOf(
            SynopEncoder.groupCloudLayer(
                oktas = 3,
                genus = CloudTypes.genusDigit("SC5")!!,
                heightM = 1200
            ),
            SynopEncoder.groupCloudLayer(
                oktas = 6,
                genus = CloudTypes.genusDigit("CS6")!!,
                heightM = 5700
            )
        )

        assertEquals(5, mainGroup.cl)
        assertEquals(0, mainGroup.cm)
        assertEquals(6, mainGroup.ch)
        assertEquals(listOf("83640", "86269"), supplementaryGroups)
    }

    @Test
    fun cloudBaseBelowFiveThousandFeetPreventsCavok() {
        assertEquals(true, cloudLayerPreventsCavok(1499, "SC4"))
        assertEquals(true, cloudLayerPreventsCavok(1500, "SC4"))
        assertEquals(true, cloudLayerPreventsCavok(1523, "SC4"))
    }

    @Test
    fun cloudBaseAtOrAboveFiveThousandFeetAllowsCavokWhenOtherConditionsAreSatisfied() {
        assertEquals(false, cloudLayerPreventsCavok(1524, "SC4"))
        assertEquals(false, cloudLayerPreventsCavok(1525, "SC4"))
    }

    @Test
    fun cu2Cb3AndCb9PreventCavokAtAnyCloudBaseHeight() {
        for (heightM in listOf(100, 1500, 3000)) {
            assertEquals(true, cloudLayerPreventsCavok(heightM, "CU2"))
            assertEquals(true, cloudLayerPreventsCavok(heightM, "CB3"))
            assertEquals(true, cloudLayerPreventsCavok(heightM, "CB9"))
        }
    }

    @Test
    fun metarCloudSelectionOmitsThirdLayerBelowFiveOktas() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "CB3", 900),
            CloudTypes.CloudLayer("4", "SC4", 1050),
            CloudTypes.CloudLayer("2", "NS2", 2400)
        )

        val groups = MetarEncoder.selectCloudLayers(layers).map { layer ->
            val oktas = CloudTypes.amountToOktas(layer.amount)!!
            MetarEncoder.cloudHeightGroupMeters(
                MetarEncoder.cloudAmountCode(oktas),
                layer.heightM!!,
                MetarEncoder.metarCloudSuffix(layer.typeLabel)
            )
        }

        assertEquals(listOf("FEW030CB", "SCT035"), groups)
    }

    @Test
    fun metarCloudSelectionAddsSignificantConvectionNotOtherwiseSelected() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "ST6", 600),
            CloudTypes.CloudLayer("2", "NS2", 900),
            CloudTypes.CloudLayer("3", "AC3", 1200),
            CloudTypes.CloudLayer("4", "SC4", 1500),
            CloudTypes.CloudLayer("5", "CB3", 1800)
        )

        val selected = MetarEncoder.selectCloudLayers(layers)

        // First: ST6 (any amount); second: AC3 (>2); third: CB3 (>4).
        // CB3 is also convective, but must not be duplicated as an additional group.
        assertEquals(listOf("ST6", "AC3", "CB3"), selected.map { it.typeLabel })
    }

    @Test
    fun metarCloudSelectionRetainsCbEvenWhenItDoesNotMeetStandardLayerThresholds() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "ST6", 600),
            CloudTypes.CloudLayer("3", "SC4", 900),
            CloudTypes.CloudLayer("2", "CB3", 1200),
            CloudTypes.CloudLayer("2", "NS2", 1500)
        )

        assertEquals(
            listOf("ST6", "SC4", "CB3"),
            MetarEncoder.selectCloudLayers(layers).map { it.typeLabel }
        )
    }

    @Test
    fun hshsTable1677UsesLowerCodeBetweenListedHeights() {
        assertEquals(69, CloudTypes.hshsCode(5700))
        assertEquals("86269", SynopEncoder.groupCloudLayer(6, 2, 5700))

        assertEquals(70, CloudTypes.hshsCode(6000))
        assertEquals("86270", SynopEncoder.groupCloudLayer(6, 2, 6000))
    }

    @Test
    fun nhSumsLowCloudAmountsAtTheSameBaseHeight() {
        val result = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("2", "CB3", 900),
                CloudTypes.CloudLayer("3", "SC4", 900),
                CloudTypes.CloudLayer("6", "AC3", 3000)
            )
        )
        assertEquals(5, result.nh)
        assertEquals(3, result.cl) // CB3 has WMO priority over SC4 regardless of amount.
        assertEquals(3, result.cm)
    }


    @Test
    fun cumulonimbusHasPriorityOverGreaterStratocumulusAmount() {
        val result = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("1", "CB3", 900),
                CloudTypes.CloudLayer("4", "SC4", 1050),
                CloudTypes.CloudLayer("2", "NS2", 2400)
            )
        )
        assertEquals(3, result.cl)
        assertEquals(2, result.cm)
        assertEquals(0, result.ch)
        assertEquals("84320", SynopEncoder.group8_clouds(4, result.cl, result.cm, result.ch))
    }

    @Test
    fun cloudCodeSelectionUsesWmoPriorityRatherThanLargestAmount() {
        val cm = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("1", "AC3", 3000),
                CloudTypes.CloudLayer("8", "NS2", 2400)
            )
        )
        assertEquals(7, cm.cm)

        val ch = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("1", "CS8", 6000),
                CloudTypes.CloudLayer("8", "CS7", 7000)
            )
        )
        assertEquals(7, ch.ch)
    }

    @Test
    fun clFallbackUsesPredominantCloudWhenNoHigherPriorityConditionApplies() {
        val result = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("5", "SC5", 900),
                CloudTypes.CloudLayer("2", "CU1", 1000)
            )
        )
        assertEquals(5, result.cl)
    }

    @Test
    fun nhNeverExceedsTotalCloudAmountN() {
        val layers = listOf(
            CloudTypes.CloudLayer("4", "CB3", 900),
            CloudTypes.CloudLayer("4", "SC4", 900)
        )

        // Same-height low-cloud amounts add to 8, but N=5 limits Nh to 5.
        assertEquals(5, CloudTypes.derive(layers, "5").nh)
        // The same observation with N=3 must not produce Nh greater than 3.
        assertEquals(3, CloudTypes.derive(layers, "3").nh)
    }

    @Test
    fun traceTotalCloudAmountLimitsNhToOne() {
        val layers = listOf(
            CloudTypes.CloudLayer("TR", "CB3", 900),
            CloudTypes.CloudLayer("TR", "SC4", 900)
        )
        assertEquals(1, CloudTypes.derive(layers, "TR").nh)
    }

    @Test
    fun nhUsesTheLargestLowCloudAmountWhenBaseHeightsDiffer() {
        val result = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("2", "CB3", 900),
                CloudTypes.CloudLayer("4", "SC4", 1050),
                CloudTypes.CloudLayer("8", "AC3", 3000)
            )
        )
        assertEquals(4, result.nh)
    }

    @Test
    fun nhUsesMediumCloudsOnlyWhenNoLowCloudIsPresent() {
        val result = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("3", "AC3", 3000),
                CloudTypes.CloudLayer("6", "CS6", 6000)
            )
        )
        assertEquals(3, result.nh)
    }

    @Test
    fun highCloudsAloneGiveZeroNh() {
        val result = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("6", "CS6", 6000),
                CloudTypes.CloudLayer("8", "CI3", 9000)
            )
        )
        assertEquals(0, result.nh)
    }

    @Test
    fun sameHeightNhSumIsCappedAtEightOktas() {
        val result = CloudTypes.derive(
            listOf(
                CloudTypes.CloudLayer("5", "CB3", 900),
                CloudTypes.CloudLayer("5", "SC4", 900)
            )
        )
        assertEquals(8, result.nh)
    }

    @Test
    fun synopSelectsTheHighestApplicablePresentWeatherCode() {
        assertEquals(60, SynopEncoder.selectPresentWeatherCode(listOf(21, 60)))
        assertEquals(60, SynopEncoder.selectPresentWeatherCode(listOf(21, 60, 10)))
        assertEquals(17, SynopEncoder.selectPresentWeatherCode(listOf(17, 21, 33)))
        assertEquals(60, SynopEncoder.selectPresentWeatherCode(listOf(17, 33, 60)))
        assertEquals(29, SynopEncoder.selectPresentWeatherCode(listOf(21, 28, 29)))
        assertEquals(15, SynopEncoder.selectPresentWeatherCode(listOf(15, 21)))
        assertEquals(16, SynopEncoder.selectPresentWeatherCode(listOf(16, 29)))
        assertEquals(null, SynopEncoder.selectPresentWeatherCode(emptyList()))
    }

    @Test
    fun pastWeatherSlashIsPreservedInSynopGroup7() {
        assertEquals("700//", SynopEncoder.group7_weather(0, "/", "/"))
        assertEquals("760/2", SynopEncoder.group7_weather(60, "/", "2"))
    }

    @Test
    fun metarDoesNotEncodeTraceNonConvectiveCloudAsFewButKeepsTraceCb() {
        val nonConvective = listOf(
            CloudTypes.CloudLayer("TR", "SC4", 900),
            CloudTypes.CloudLayer("2", "CU1", 1200)
        )
        assertEquals(
            listOf("CU1"),
            MetarEncoder.selectCloudLayers(nonConvective).map { it.typeLabel }
        )

        val convective = listOf(
            CloudTypes.CloudLayer("TR", "CB3", 900),
            CloudTypes.CloudLayer("2", "SC4", 1200)
        )
        assertEquals(
            listOf("CB3", "SC4"),
            MetarEncoder.selectCloudLayers(convective).map { it.typeLabel }
        )
    }

    @Test
    fun synopCloudTypesMapToMetarConvectiveSuffixes() {
        assertEquals("TCU", MetarEncoder.metarCloudSuffix("CU2"))
        assertEquals("CB", MetarEncoder.metarCloudSuffix("CB3"))
        assertEquals("CB", MetarEncoder.metarCloudSuffix("CB9"))
        assertEquals("", MetarEncoder.metarCloudSuffix("CU1"))
        assertEquals("", MetarEncoder.metarCloudSuffix("SC4"))
        assertEquals("", MetarEncoder.metarCloudSuffix("AS1"))

        val synopCloud = CloudTypes.derive(listOf(CloudTypes.CloudLayer("1", "CU2", 1200)))
        assertEquals(2, synopCloud.cl)
    }

    @Test
    fun cu2IsSelectedAndEncodedAsTcuAutomatically() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "CU1", 900),
            CloudTypes.CloudLayer("1", "CU2", 1200),
            CloudTypes.CloudLayer("2", "NS2", 2400)
        )

        assertEquals(
            listOf("CU1", "CU2"),
            MetarEncoder.selectCloudLayers(layers).map { it.typeLabel }
        )
        assertEquals("FEW040TCU", MetarEncoder.cloudHeightGroupMeters(
            "FEW",
            1200,
            MetarEncoder.metarCloudSuffix("CU2")
        ))
    }

    @Test
    fun metarCloudBaseHeightsUseThirtyMetreStepsToThreeThousandMetres() {
        assertEquals("FEW030", MetarEncoder.cloudHeightGroupMeters("FEW", 900))
        assertEquals("SCT035", MetarEncoder.cloudHeightGroupMeters("SCT", 1050))
        assertEquals("BKN100", MetarEncoder.cloudHeightGroupMeters("BKN", 3000))
        assertEquals("FEW///", MetarEncoder.cloudHeightGroupMeters("FEW", null))
    }

    @Test
    fun metarCloudBaseHeightsAboveThreeThousandMetresUseThreeHundredMetreSteps() {
        assertEquals("FEW100", MetarEncoder.cloudHeightGroupMeters("FEW", 3001))
        assertEquals("FEW110", MetarEncoder.cloudHeightGroupMeters("FEW", 3300))
        assertEquals("FEW110", MetarEncoder.cloudHeightGroupMeters("FEW", 3352))
        assertEquals("FEW110", MetarEncoder.cloudHeightGroupMeters("FEW", 3599))
        assertEquals("SCT120", MetarEncoder.cloudHeightGroupMeters("SCT", 3600))
        assertEquals("BKN180", MetarEncoder.cloudHeightGroupMeters("BKN", 5700))
        assertEquals("BKN190", MetarEncoder.cloudHeightGroupMeters("BKN", 5850))
        assertEquals("SCT190", MetarEncoder.cloudHeightGroupMeters("SCT", 5999))
        assertEquals("SCT200", MetarEncoder.cloudHeightGroupMeters("SCT", 6000))
        assertEquals("SCT200", MetarEncoder.cloudHeightGroupMeters("SCT", 6100))
        assertEquals("SCT200", MetarEncoder.cloudHeightGroupMeters("SCT", 6299))
        assertEquals("SCT210", MetarEncoder.cloudHeightGroupMeters("SCT", 6300))
    }

    @Test
    fun mediumCloudPriorityMatchesWmoCodingInstructions() {
        fun cm(vararg types: String): Int = CloudTypes.derive(
            types.mapIndexed { index, type ->
                CloudTypes.CloudLayer("1", type, 3000 + index * 300)
            }
        ).cm

        // WMO priority: AC6, AC5 and AC4 precede AC7.
        assertEquals(6, cm("AC6", "AC7"))
        assertEquals(5, cm("AC5", "AC7"))
        assertEquals(4, cm("AC4", "AC7"))
        assertEquals(7, cm("AC7", "AC3"))

        // AC with AS/NS is code 7, unless AC9 or AC8 takes precedence.
        assertEquals(7, cm("AC3", "AS1"))
        assertEquals(8, cm("AC8", "AC6"))
        assertEquals(9, cm("AC9", "AC8"))
    }

    @Test
    fun synopLowestCloudHeightUsesWmoTable1600Boundaries() {
        val cases = listOf(
            49 to "0", 50 to "1", 99 to "1", 100 to "2",
            199 to "2", 200 to "3", 299 to "3", 300 to "4",
            599 to "4", 600 to "5", 999 to "5", 1000 to "6",
            1499 to "6", 1500 to "7", 1999 to "7", 2000 to "8",
            2499 to "8", 2500 to "9"
        )
        cases.forEach { (heightM, expected) ->
            assertEquals("height=$heightM m", expected, CloudTypes.hCodeForHeight(heightM))
        }
    }

    @Test
    fun synopCloudLayerHeightUsesWmoTable1677Boundaries() {
        val cases = listOf(
            29 to 0,
            30 to 1,
            1500 to 50,
            1501 to 50,
            1799 to 50,
            1800 to 56,
            9000 to 80,
            9001 to 80,
            10499 to 80,
            10500 to 81,
            21000 to 88,
            21001 to 89
        )
        cases.forEach { (heightM, expected) ->
            assertEquals("height=$heightM m", expected, CloudTypes.hshsCode(heightM))
        }
        assertEquals("84070", SynopEncoder.groupCloudLayer(4, 0, 6000))
        assertEquals("84089", SynopEncoder.groupCloudLayer(4, 0, 21001))
    }

    @Test
    fun sampleCuAndCsLayersEncodeToExpectedMetarCloudGroups() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "CU1", 1200),
            CloudTypes.CloudLayer("4", "CS6", 6000)
        )

        val groups = MetarEncoder.selectCloudLayers(layers).map { layer ->
            val oktas = CloudTypes.amountToOktas(layer.amount)!!
            MetarEncoder.cloudHeightGroupMeters(
                MetarEncoder.cloudAmountCode(oktas),
                layer.heightM,
                MetarEncoder.metarCloudSuffix(layer.typeLabel)
            )
        }

        assertEquals(listOf("FEW040", "SCT200"), groups)
    }

    @Test
    fun metarExampleOneReportsOnlyFirstAndSecondLayers() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "FS,FC7", 300),
            CloudTypes.CloudLayer("3", "AC3", 2400),
            CloudTypes.CloudLayer("4", "CS6", 5700)
        )
        val groups = MetarEncoder.selectCloudLayers(layers).map { MetarEncoder.cloudLayerGroup(it) }
        assertEquals(listOf("FEW010", "SCT080"), groups)
    }

    @Test
    fun metarExampleTwoSelectsCbAndNextLayerAboveFourOktas() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "FS,FC7", 450),
            CloudTypes.CloudLayer("3", "CB3", 1200),
            CloudTypes.CloudLayer("4", "AC3", 2700),
            CloudTypes.CloudLayer("5", "CS6", 5400)
        )
        val groups = MetarEncoder.selectCloudLayers(layers).map { MetarEncoder.cloudLayerGroup(it) }
        assertEquals(listOf("FEW015", "SCT040CB", "BKN180"), groups)
    }

    @Test
    fun metarExampleThreeAddsCbAsExtraLayerWhenItsAmountDoesNotMeetSecondLayerThreshold() {
        val layers = listOf(
            CloudTypes.CloudLayer("1", "FS,FC7", 150),
            CloudTypes.CloudLayer("2", "CB9", 750),
            CloudTypes.CloudLayer("4", "AS1", 2400),
            CloudTypes.CloudLayer("8", "CS6", 5100)
        )
        val groups = MetarEncoder.selectCloudLayers(layers).map { MetarEncoder.cloudLayerGroup(it) }
        assertEquals(listOf("FEW005", "FEW025CB", "SCT080", "OVC170"), groups)
    }

    @Test
    fun metarMergesCollocatedCbAndTcuAndUsesTheirCombinedAmount() {
        val layers = listOf(
            CloudTypes.CloudLayer("3", "CU2", 1500),
            CloudTypes.CloudLayer("1", "CB9", 1500)
        )
        val selected = MetarEncoder.selectCloudLayers(layers)
        assertEquals(1, selected.size)
        assertEquals("4", selected.single().amount)
        assertEquals("CB9", selected.single().typeLabel)
        assertEquals(listOf("SCT050CB"), selected.map { MetarEncoder.cloudLayerGroup(it) })
    }

    @Test
    fun metarKeepsCbAndTcuSeparateWhenTheirBaseHeightsDiffer() {
        val layers = listOf(
            CloudTypes.CloudLayer("3", "CU2", 1500),
            CloudTypes.CloudLayer("1", "CB9", 1800)
        )
        assertEquals(
            listOf("SCT050TCU", "FEW060CB"),
            MetarEncoder.selectCloudLayers(layers).map { MetarEncoder.cloudLayerGroup(it) }
        )
    }

    @Test
    fun metarSupportsIrimoAwosPartialCloudDetectionExamples() {
        assertEquals("BKN///", MetarEncoder.cloudLayerGroup(
            CloudTypes.CloudLayer("5", "-", null)
        ))
        assertEquals("///015", MetarEncoder.cloudLayerGroup(
            CloudTypes.CloudLayer("/", "-", 450)
        ))
        assertEquals("///CB", MetarEncoder.cloudLayerGroup(
            CloudTypes.CloudLayer("/", "CB3", null)
        ))
    }

    @Test
    fun metarNscRequiresKnownBasesAtOrAboveFiveThousandFeetAndNoConvection() {
        assertEquals(true, MetarEncoder.shouldReportNsc(
            listOf(CloudTypes.CloudLayer("4", "CS6", 1524))
        ))
        assertEquals(false, MetarEncoder.shouldReportNsc(
            listOf(CloudTypes.CloudLayer("4", "CS6", 1523))
        ))
        assertEquals(false, MetarEncoder.shouldReportNsc(
            listOf(CloudTypes.CloudLayer("4", "CB3", 3000))
        ))
        assertEquals(false, MetarEncoder.shouldReportNsc(
            listOf(CloudTypes.CloudLayer("4", "CS6", null))
        ))
        assertEquals(false, MetarEncoder.shouldReportNsc(
            listOf(CloudTypes.CloudLayer("4", "/", 3000))
        ))
    }

    @Test
    fun cavokCloudThresholdUsesTheMetricEquivalentOfFiveThousandFeet() {
        assertEquals(true, cloudLayerPreventsCavok(1523, "CS6"))
        assertEquals(false, cloudLayerPreventsCavok(1524, "CS6"))
        assertEquals(true, cloudLayerPreventsCavok(null, "CS6"))
        assertEquals(true, cloudLayerPreventsCavok(3000, "CB3"))
        assertEquals(true, cloudLayerPreventsCavok(3000, "CU2"))
        assertEquals(true, cloudLayerPreventsCavok(3000, "/"))
    }

    @Test
    fun verticalVisibilityReportsUnknownHeightAsSlashes() {
        assertEquals("VV///", MetarEncoder.verticalVisibilityGroup(null))
        assertEquals("VV015", MetarEncoder.verticalVisibilityGroup(450))
    }

    @Test
    fun synopPresentWeatherCodesAreConvertedToMetarGroupsWherePossible() {
        assertEquals(listOf("TS"), MetarWeather.fromSynopWw(13))
        assertEquals(listOf("TS"), MetarWeather.fromSynopWw(17))
        assertEquals(listOf("TS", "DS"), MetarWeather.fromSynopWw(98))
        assertEquals(listOf("TS"), MetarWeather.fromSynopWw(95))
        assertEquals(listOf("TS"), MetarWeather.fromSynopWw(97))
        assertEquals(listOf("TS"), MetarWeather.fromSynopWw(96))
        assertEquals(listOf("TS"), MetarWeather.fromSynopWw(99))
        assertEquals(listOf("IC"), MetarWeather.fromSynopWw(76))
        assertEquals(false, MetarWeather.hasUnmappedCurrentWeather(76))
        assertEquals(emptyList<String>(), MetarWeather.toMetarGroups(listOf(95)))
        assertEquals(emptyList<String>(), MetarWeather.toMetarGroups(listOf(96)))
        assertEquals(emptyList<String>(), MetarWeather.toMetarGroups(listOf(13, 87)))
        assertEquals(emptyList<String>(), MetarWeather.toMetarGroups(listOf(13, 93)))
        assertEquals(listOf("-TSRA"), MetarWeather.toMetarGroups(listOf(95, 60)))
        assertEquals(listOf("TSSN"), MetarWeather.toMetarGroups(listOf(95, 72)))
        assertEquals(listOf("TSPL"), MetarWeather.toMetarGroups(listOf(96, 79)))
    }

    @Test
    fun synopPastHourCodesAreNotReportedAsCurrentMetarWeather() {
        for (ww in 20..29) {
            assertEquals("ww=$ww", emptyList<String>(), MetarWeather.fromSynopWw(ww))
        }
    }

    @Test
    fun synopCodesWithoutAnExactMetarPresentWeatherEquivalentAreNotGuessed() {
        for (ww in listOf(14, 15, 16, 78, 87, 88, 89, 90, 93, 94)) {
            assertEquals("ww=$ww", emptyList<String>(), MetarWeather.fromSynopWw(ww))
            assertEquals(true, MetarWeather.hasUnmappedCurrentWeather(ww))
        }
        assertEquals(false, MetarWeather.hasUnmappedCurrentWeather(null))
    }

    @Test
    fun metarMistFogAndLithometeorVisibilityCriteriaAreApplied() {
        assertEquals(listOf("BR"), MetarWeather.fromSynopWw(10, 1000))
        assertEquals(listOf("BR"), MetarWeather.fromSynopWw(10, 5000))
        assertEquals(emptyList<String>(), MetarWeather.fromSynopWw(10, 999))
        assertEquals(emptyList<String>(), MetarWeather.fromSynopWw(10, 5001))
        assertEquals(listOf("FG"), MetarWeather.fromSynopWw(42, 999))
        assertEquals(emptyList<String>(), MetarWeather.fromSynopWw(42, 1000))
        assertEquals(listOf("FU"), MetarWeather.fromSynopWw(4, 5000))
        assertEquals(emptyList<String>(), MetarWeather.fromSynopWw(4, 5001))
        // Blowing dust is not subject to the widespread-lithometeor visibility filter.
        assertEquals(listOf("BLDU"), MetarWeather.fromSynopWw(7, 10000))
    }

    @Test
    fun simultaneousPrecipitationTypesAreCombinedIntoOneMetarGroup() {
        assertEquals(listOf("-DZRA"), MetarWeather.toMetarGroups(listOf(50, 60)))
        assertEquals(listOf("-RASN"), MetarWeather.toMetarGroups(listOf(60, 70)))
        assertEquals(listOf("-SHRASN"), MetarWeather.toMetarGroups(listOf(80, 85)))
    }

    @Test
    fun precipitationDominanceFollowsThePrimaryWeatherSelectionOrder() {
        // The first selected precipitation form is the observer-designated dominant type.
        assertEquals(listOf("-SNRA"), MetarWeather.toMetarGroups(listOf(70, 60)))
        assertEquals(listOf("-RASN"), MetarWeather.toMetarGroups(listOf(60, 70)))
    }

    @Test
    fun incompatiblePrecipitationDescriptorsRemainSeparateGroups() {
        assertEquals(listOf("-FZRA", "-SN"), MetarWeather.toMetarGroups(listOf(66, 70)))
        assertEquals(listOf("-RA", "DRSN"), MetarWeather.toMetarGroups(listOf(36, 60)))
    }

    @Test
    fun blowingAndDriftingSnowAreReportedWithoutMetarIntensityQualifiers() {
        assertEquals(listOf("DRSN"), MetarWeather.fromSynopWw(36))
        assertEquals(listOf("DRSN"), MetarWeather.fromSynopWw(37))
        assertEquals(listOf("BLSN"), MetarWeather.fromSynopWw(38))
        assertEquals(listOf("BLSN"), MetarWeather.fromSynopWw(39))
        assertEquals(listOf("+DS"), MetarWeather.fromSynopWw(33))
        assertEquals(listOf("FZDZ"), MetarWeather.fromSynopWw(57))
        assertEquals(listOf("FZRA"), MetarWeather.fromSynopWw(67))
    }

    @Test
    fun mixedPrecipitationUsesIntensityOnlyWhenAllComponentsAgree() {
        assertEquals(listOf("+RASN"), MetarWeather.toMetarGroups(listOf(64, 74)))
        assertEquals(listOf("RASN"), MetarWeather.toMetarGroups(listOf(64, 70)))
    }

    @Test
    fun blowingSnowIsOrderedAfterPrecipitationAndBeforeOtherPhenomena() {
        assertEquals(
            listOf("-RA", "BLSN", "SQ"),
            MetarWeather.toMetarGroups(listOf(18, 39, 60))
        )
    }

    @Test
    fun independentMetarPhenomenaUsePrecipitationObscurationOtherOrder() {
        assertEquals(
            listOf("-TSRA", "BR", "SQ"),
            MetarWeather.toMetarGroups(listOf(18, 10, 13, 60), 3000)
        )
        assertEquals(
            listOf("-SHRA", "FG", "SQ"),
            MetarWeather.toMetarGroups(listOf(18, 42, 80), 500)
        )
    }

    @Test
    fun thunderstormIsCombinedWithCompatiblePrecipitation() {
        assertEquals(listOf("-TSRA"), MetarWeather.toMetarGroups(listOf(13, 60)))
        assertEquals(listOf("-TSRA"), MetarWeather.toMetarGroups(listOf(96, 60)))
    }

    @Test
    fun thunderstormDescriptorTakesPrecedenceOverShowers() {
        assertEquals(listOf("-TSRA"), MetarWeather.toMetarGroups(listOf(13, 80)))
        assertEquals(listOf("-TSSN"), MetarWeather.toMetarGroups(listOf(95, 85)))
        assertEquals(listOf("MIFG"), MetarWeather.fromSynopWw(11, 3000))
        assertEquals(listOf("MIFG"), MetarWeather.fromSynopWw(12, 9999))
        assertEquals(listOf("MIFG"), MetarWeather.fromSynopWw(12, 15000))
        assertEquals(emptyList<String>(), MetarWeather.fromSynopWw(11, 500))
        assertEquals(emptyList<String>(), MetarWeather.fromSynopWw(11, null))
    }

    @Test
    fun independentWeatherGroupsAreOrderedAndLimitedToThree() {
        assertEquals(listOf("-RA", "BR", "SQ"), MetarWeather.toMetarGroups(listOf(18, 10, 60), 3000))
        assertEquals(3, MetarWeather.toMetarGroups(listOf(98, 60, 10), 3000).size)
    }

    @Test
    fun everyWmoPresentWeatherCodeCanBeProcessed() {
        for (ww in 0..99) {
            val groups = MetarWeather.fromSynopWw(ww)
            assertEquals("ww=$ww has too many METAR groups", true, groups.size <= 3)
        }
    }

}
