package dev.akinova.zero.kernel.runtime.internal;

import dev.akinova.zero.kernel.runtime.Component;

/** Top-level fixtures for the component scanner; package-private classes are valid components. */
@Component
final class ScannerComponentFixture {}

@Component
abstract class AbstractScannerComponentFixture {}

final class PlainScannerFixture {}
