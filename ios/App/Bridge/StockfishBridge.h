#import <Foundation/Foundation.h>

/// Runs the unchanged Stockfish engine inside the app process and talks UCI with it through two queues
/// (iOS does not allow starting a separate engine process).
@interface StockfishBridge : NSObject
/// Starts the engine thread once; later calls do nothing.
+ (void)start;
/// Sends one UCI command line.
+ (void)send:(NSString *)line;
/// Blocks until the engine prints a line; nil after the engine has quit.
+ (NSString *)readLine;
@end
