// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

import type { ChoiceSchema, SealedChoiceSchema } from "./schemas/choice.js";
import type { ConstantSchema } from "./schemas/constant.js";
import type {
  AnySchema,
  ArraySchema,
  BinarySchema,
  BooleanSchema,
  ByteArraySchema,
  DateSchema,
  DateTimeSchema,
  DictionarySchema,
  GroupSchema,
  NumberSchema,
  ObjectSchema,
  Schema,
  StringSchema,
  TimeSchema,
  UnixTimeSchema,
  UriSchema,
  UuidSchema,
} from "./schemas/model.js";
import { SchemaType } from "./schemas/model.js";
import type { OrSchema } from "./schemas/relationship.js";
import type { DurationSchema } from "./schemas/time.js";

/** the full set of schemas for a given service, categorized into convenient collections */
export interface Schemas {
  /** a collection of items */
  arrays?: Array<ArraySchema>;
  /** an associative array (ie, dictionary, hashtable, etc) */
  dictionaries?: Array<DictionarySchema>;
  /** a true or false value */
  booleans?: Array<BooleanSchema>;
  /** a number value */
  numbers?: Array<NumberSchema>;
  /** an object of some type */
  objects?: Array<ObjectSchema>;
  /** a string of characters  */
  strings?: Array<StringSchema>;
  /** UnixTime */
  unixtimes?: Array<UnixTimeSchema>;
  /** ByteArray -- an array of bytes */
  byteArrays?: Array<ByteArraySchema>;
  /** a Date */
  dates?: Array<DateSchema>;
  /** a time */
  times?: Array<TimeSchema>;
  /** a DateTime */
  dateTimes?: Array<DateTimeSchema>;
  /** a Duration */
  durations?: Array<DurationSchema>;
  /** a universally unique identifier  */
  uuids?: Array<UuidSchema>;
  /** an URI of some kind */
  uris?: Array<UriSchema>;
  /** a choice between one of several  values (ie, 'enum')
   *
   * @description - this is essentially can be thought of as an 'enum'
   * that is a choice between one of several items, but an unspecified value is permitted.
   */
  choices?: Array<ChoiceSchema>;
  /** a choice between one of several  values (ie, 'enum')
   *
   * @description - this is essentially can be thought of as an 'enum'
   * that is a choice between one of several items, but an unknown value is not allowed.
   */
  sealedChoices?: Array<SealedChoiceSchema>;
  /** a constant value */
  constants?: Array<ConstantSchema>;
  ors?: Array<OrSchema>;
  binaries?: Array<BinarySchema>;
  groups?: Array<GroupSchema>;
  any?: Array<AnySchema>;
}

const indexedRegistries = new WeakSet<Schemas>();
const stableShapes = new WeakSet<Schema>();
const collectionIndexes = new WeakMap<Schema[], CollectionIndex>();

interface CollectionIndex {
  identities: Set<Schema>;
  firstByShape: Map<string, number>;
  mutableIndices: number[];
}

/** Enable indexing for emitter-owned collections, which are only modified by addSchema. */
export function createSchemas(indexShapes = false): Schemas {
  const schemas = {};
  if (indexShapes) indexedRegistries.add(schemas);
  return schemas;
}

export function addSchema<T extends Schema>(schemas: Schemas, schema: T): T;
export function addSchema(schemas: Schemas, schema: Schema): Schema {
  const registerSchema = indexedRegistries.has(schemas) ? registerIndexed : register;
  switch (schema.type) {
    case SchemaType.Any:
      if (!schemas.any?.[0]) schemas.any = [schema];
      return schemas.any[0];
    case SchemaType.Array:
      return registerSchema((schemas.arrays ??= []), schema, true);
    case SchemaType.Dictionary:
      return registerSchema((schemas.dictionaries ??= []), schema, true);
    case SchemaType.Boolean:
      return registerSchema((schemas.booleans ??= []), schema, true);
    case SchemaType.Integer:
    case SchemaType.Number:
      return registerSchema((schemas.numbers ??= []), schema, true);
    case SchemaType.String:
      return registerSchema((schemas.strings ??= []), schema, true);
    case SchemaType.UnixTime:
      return registerSchema((schemas.unixtimes ??= []), schema, true);
    case SchemaType.ByteArray:
      return registerSchema((schemas.byteArrays ??= []), schema, true);
    case SchemaType.Date:
      return registerSchema((schemas.dates ??= []), schema, true);
    case SchemaType.Time:
      return registerSchema((schemas.times ??= []), schema, true);
    case SchemaType.DateTime:
      return registerSchema((schemas.dateTimes ??= []), schema, true);
    case SchemaType.Duration:
      return registerSchema((schemas.durations ??= []), schema, true);
    case SchemaType.Uuid:
      return registerSchema((schemas.uuids ??= []), schema, true);
    case SchemaType.Uri:
      return registerSchema((schemas.uris ??= []), schema, true);
    case SchemaType.Object:
      return registerSchema((schemas.objects ??= []), schema, false);
    case SchemaType.Group:
      return registerSchema((schemas.groups ??= []), schema, false);
    case SchemaType.Binary:
      return registerSchema((schemas.binaries ??= []), schema, false);
    case SchemaType.Or:
      return registerSchema((schemas.ors ??= []), schema, false);
    // These Java-specific schemas were not instances of the upstream registry's classes.
    case SchemaType.Choice:
      return registerSchema((schemas.choices ??= []), schema, false);
    case SchemaType.SealedChoice:
      return registerSchema((schemas.sealedChoices ??= []), schema, false);
    case SchemaType.Constant:
      return registerSchema((schemas.constants ??= []), schema, false);
  }
}

function registerIndexed<T extends Schema>(collection: T[], schema: T, deduplicate: boolean): T {
  let index = collectionIndexes.get(collection);
  if (!index) {
    index = { identities: new Set(), firstByShape: new Map(), mutableIndices: [] };
    collectionIndexes.set(collection, index);
  }

  const serialized = deduplicate && canStringify(schema) ? JSON.stringify(schema) : undefined;
  if (serialized !== undefined) {
    const stableMatch = index.firstByShape.get(serialized) ?? collection.length;
    let blocked = false;
    for (const i of index.mutableIndices) {
      if (i >= stableMatch) break;
      const existing = collection[i];
      // An earlier entry may have changed since registration, including becoming cyclic.
      if (!canStringify(existing)) {
        blocked = true;
        break;
      }
      if (JSON.stringify(existing) === serialized) return existing;
    }
    if (!blocked && stableMatch < collection.length) return collection[stableMatch];
  }

  if (index.identities.has(schema)) {
    throw new Error(`Duplicate ! ${schema.type} : ${schema.language.default.name}`);
  }
  if (deduplicate) {
    if (serialized !== undefined && freezeStableShape(schema)) {
      if (!index.firstByShape.has(serialized))
        index.firstByShape.set(serialized, collection.length);
    } else {
      index.mutableIndices.push(collection.length);
    }
  }
  index.identities.add(schema);
  collection.push(schema);
  return schema;
}

function freezeStableShape(schema: Schema): boolean {
  if (schema.type === SchemaType.Array || schema.type === SchemaType.Dictionary) {
    if (!schema.elementType || !stableShapes.has(schema.elementType)) return false;
  }
  // Only completed scalar schemas and containers of immutable elements use this path.
  // Model and choice graphs can be filled in or renamed after registration.
  function freeze(value: unknown): void {
    if (value !== null && typeof value === "object" && !Object.isFrozen(value)) {
      Object.values(value).forEach(freeze);
      Object.freeze(value);
    }
  }
  freeze(schema);
  stableShapes.add(schema);
  return true;
}

function register<T extends Schema>(collection: T[], schema: T, deduplicate: boolean): T {
  if (deduplicate && canStringify(schema)) {
    const serialized = JSON.stringify(schema);
    for (const existing of collection) {
      // The old registry stopped comparing once it encountered a cyclic candidate.
      if (!canStringify(existing)) break;
      if (JSON.stringify(existing) === serialized) return existing;
    }
  }
  if (collection.includes(schema)) {
    throw new Error(`Duplicate ! ${schema.type} : ${schema.language.default.name}`);
  }
  collection.push(schema);
  return schema;
}

function canStringify(value: unknown, ancestors = new Set<object>()): boolean {
  if (typeof value === "bigint") return false;
  if (typeof value !== "object" || value === null) return true;
  if (ancestors.has(value)) return false;
  ancestors.add(value);
  const result = Object.values(value).every((child) => canStringify(child, ancestors));
  ancestors.delete(value);
  return result;
}
