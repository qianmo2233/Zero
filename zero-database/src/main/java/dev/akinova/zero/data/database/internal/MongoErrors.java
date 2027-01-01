package dev.akinova.zero.data.database.internal;

import com.mongodb.MongoBulkWriteException;
import com.mongodb.MongoCommandException;
import com.mongodb.MongoException;
import com.mongodb.MongoWriteException;
import com.mongodb.bulk.BulkWriteError;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;

/** Maps MongoDB driver failures to stable Zero diagnostics without connection details. */
final class MongoErrors {

    private static final int DUPLICATE_KEY = 11000;
    private static final int ILLEGAL_OPERATION = 20;

    private MongoErrors() {}

    static ZeroException failure(String operation, MongoException failure) {
        ErrorCode code = ErrorCode.DATABASE_FAILED;
        if (isDuplicate(failure)) {
            code = ErrorCode.DATA_CONSTRAINT_VIOLATION;
        } else if (failure.getCode() == ILLEGAL_OPERATION) {
            code = ErrorCode.DATABASE_TRANSACTION_UNSUPPORTED;
        }
        String detail = failure.getCode() == 0 ? "" : " [Mongo code " + failure.getCode() + "]";
        return new ZeroException(
                code,
                operation
                        + " failed"
                        + detail
                        + "; check the MongoDB deployment and collection schema",
                failure);
    }

    static boolean isDuplicate(MongoException failure) {
        if (failure.getCode() == DUPLICATE_KEY) {
            return true;
        }
        if (failure instanceof MongoWriteException write
                && write.getError().getCode() == DUPLICATE_KEY) {
            return true;
        }
        if (failure instanceof MongoBulkWriteException bulk) {
            for (BulkWriteError error : bulk.getWriteErrors()) {
                if (error.getCode() == DUPLICATE_KEY) {
                    return true;
                }
            }
        }
        return failure instanceof MongoCommandException command
                && command.getErrorCode() == DUPLICATE_KEY;
    }

    static ZeroException transactionUnsupported(MongoException failure) {
        return new ZeroException(
                ErrorCode.DATABASE_TRANSACTION_UNSUPPORTED,
                "MongoDB transactions require a replica set or sharded cluster; use a replica set"
                        + " or run without DataStore.transaction()",
                failure);
    }
}
